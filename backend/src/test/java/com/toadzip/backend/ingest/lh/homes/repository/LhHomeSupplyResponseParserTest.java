package com.toadzip.backend.ingest.lh.homes.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.announcement.home.dto.AgencyHomeSupply;
import com.toadzip.backend.announcement.home.dto.AgencyHomeSupply.Group;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 실제 LH 공급정보 응답에서 뽑은 자료로 유형마다 다른 자료집합을 읽는다. */
class LhHomeSupplyResponseParserTest {

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void 주택군마다_공급호수와_예비입주자_모집인원을_읽는다() throws IOException {
        AgencyHomeSupply supply = LhHomeSupplyResponseParser.parse(excerpt("supply-131-excerpt.json")).orElseThrow();

        assertThat(supply.groups()).hasSize(6).startsWith(new Group("전북 전주시", 41, 82), new Group("전북 군산시", 2, 4));
        assertThat(supply.homeCount()).isEqualTo(56);
        assertThat(LhHomeSupplyResponseParser.parse(excerpt("supply-144-excerpt.json")).orElseThrow().groups())
                .containsExactly(new Group("경남 김해시(경보더숨시티)", 6, 18), new Group("경남 김해시(블루시티트리가)", 2, 10),
                        new Group("경남 양산시(동양해봄채)", 23, 69));
    }

    @Test
    void 집마다_신청하는_유형은_집을_한_줄씩_주므로_집_수만_센다() throws IOException {
        assertThat(LhHomeSupplyResponseParser.parse(excerpt("supply-136-excerpt.json"))).get()
                .isEqualTo(new AgencyHomeSupply(List.of(), 3));
    }

    @Test
    void 공급_줄이_없으면_비우고_숫자가_아닌_호수는_모르는_값이다() {
        assertThat(LhHomeSupplyResponseParser.parse(json.readTree("[{\"dsSch\":[{}]},{\"dsList01Nm\":[{}]}]"))).isEmpty();
        assertThat(LhHomeSupplyResponseParser.parse(json.readTree("""
                [{"dsList01":[{"DNG_HS_ADR":"가","LTR_SPL_RMNO":"1,234","QUP_CNT":"미정"},{"DNG_HS_ADR":"나","LTR_SPL_RMNO":""}]}]""")))
                .get().isEqualTo(new AgencyHomeSupply(List.of(new Group("가", 1234, null), new Group("나", null, null)), null));
    }

    private JsonNode excerpt(String name) throws IOException {
        try (InputStream file = getClass().getResourceAsStream("/ingest/lh/" + name)) {
            return json.readTree(file);
        }
    }
}
