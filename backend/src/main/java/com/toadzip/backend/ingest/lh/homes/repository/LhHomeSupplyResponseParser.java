package com.toadzip.backend.ingest.lh.homes.repository;

import com.toadzip.backend.announcement.home.dto.AgencyHomeSupply;
import com.toadzip.backend.ingest.lh.collection.repository.LhResponseDatasetReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import tools.jackson.databind.JsonNode;

/**
 * LH 공급정보 응답에서 매입임대 공고의 공급 규모를 읽는다. 주택군으로 모집하는 유형은 주택군마다 공급호수(LTR_SPL_RMNO)와 모집인원(QUP_CNT)을
 * 주고, 집마다 신청하는 유형은 집을 한 줄씩 준다. 유형에 따라 dsList01이나 dsList02로 온다.
 *
 * <p>모집인원은 예비입주자 수다. LH 공고문이 '예비입주자 모집인원은 공급대상 주택의 2배수'처럼 적고, 공급정보의 수가 그 배수와 같다.
 */
public final class LhHomeSupplyResponseParser {

    private static final List<String> DATASETS = List.of("dsList01", "dsList02");

    private LhHomeSupplyResponseParser() {
    }

    /** 공급 줄이 없으면 비어 있다. */
    public static Optional<AgencyHomeSupply> parse(JsonNode response) {
        return DATASETS.stream().map(name -> rows(response, name)).filter(rows -> !rows.isEmpty()).findFirst()
                .map(LhHomeSupplyResponseParser::supply);
    }

    private static List<JsonNode> rows(JsonNode response, String dataset) {
        List<JsonNode> rows = new ArrayList<>();
        for (JsonNode entry : response) {
            entry.path(dataset).forEach(rows::add);
        }
        return rows;
    }

    private static AgencyHomeSupply supply(List<JsonNode> rows) {
        if (rows.stream().noneMatch(row -> row.has("LTR_SPL_RMNO"))) {
            return new AgencyHomeSupply(List.of(), rows.size());
        }
        List<AgencyHomeSupply.Group> groups = rows.stream().map(row -> new AgencyHomeSupply.Group(
                text(row, "DNG_HS_ADR"), count(row, "LTR_SPL_RMNO"), count(row, "QUP_CNT"))).toList();
        List<Integer> homes = groups.stream().map(AgencyHomeSupply.Group::homeCount).toList();
        return new AgencyHomeSupply(groups,
                homes.contains(null) ? null : homes.stream().mapToInt(Integer::intValue).sum());
    }

    private static String text(JsonNode row, String field) {
        return Optional.ofNullable(LhResponseDatasetReader.text(row, field)).orElse("");
    }

    private static Integer count(JsonNode row, String field) {
        return Stream.of(text(row, field).replace(",", "").strip()).filter(value -> value.matches("[0-9]{1,6}"))
                .map(Integer::valueOf).findFirst().orElse(null);
    }
}
