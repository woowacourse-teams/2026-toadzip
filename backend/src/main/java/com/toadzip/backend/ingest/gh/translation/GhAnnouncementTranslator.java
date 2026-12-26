package com.toadzip.backend.ingest.gh.translation;

import com.toadzip.backend.announcement.domain.AgencyAnnouncementSnapshot;
import com.toadzip.backend.announcement.domain.SourceKey;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.ingest.gh.collection.domain.GhAnnouncementSource;
import com.toadzip.backend.ingest.domain.SourceAttachment;
import com.toadzip.backend.ingest.refinement.domain.AgencyAnnouncementTranslation;
import com.toadzip.backend.ingest.refinement.domain.ComplexHint;
import com.toadzip.backend.ingest.refinement.domain.RevisionRule.Marker;
import com.toadzip.backend.ingest.refinement.domain.RevisionRule;
import com.toadzip.backend.ingest.refinement.service.AgencyAnnouncementTranslator;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * GH 공고를 공고 값으로 번역한다. 원천만 보고 기존 공고 값을 넣지 않으며, 원천에 없는 값은 null(모름)이다. GH 게시판은 일정·모집유형·
 * 정정 사유를 주지 않는다. 원천 주택형은 옮기지 않는다(공급정보는 공고문 PDF에서만 읽는다).
 */
@Component
public class GhAnnouncementTranslator implements AgencyAnnouncementTranslator<GhAnnouncementSource> {

    /** GH 게시판은 공고명 앞뒤의 `[정정공고]`, `(수정)`으로 정정만 표시한다. 원공고는 90일 안에서 찾는다. */
    public static final RevisionRule REVISION_RULE = new RevisionRule(List.of(
            Marker.correction("^\\s*(\\[정정공고\\]|\\(수정\\))\\s*"),
            Marker.correction("\\s*(\\[정정공고\\]|\\(수정\\))\\s*$")), 90);

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Override
    public AgencyCode agency() {
        return AgencyCode.GH;
    }

    @Override
    public RevisionRule revisionRule() {
        return REVISION_RULE;
    }

    @Override
    public Optional<AgencyAnnouncementTranslation> translate(GhAnnouncementSource source) {
        RentalType supplyType = rentalType(source.getSupplyType());
        AgencyAnnouncementSnapshot snapshot = new AgencyAnnouncementSnapshot(source.getTitle(), source.getPostedDate(),
                source.getOriginalUrl(), supplyType, null, null, null,
                List.of(String.valueOf(source.getTitle()), String.valueOf(source.getPostedDate()),
                        String.valueOf(source.getOriginalUrl()), String.valueOf(supplyType)));
        return Optional.of(new AgencyAnnouncementTranslation(SourceKey.parse(source.getSourceKey()), snapshot,
                source.getAttachments() == null ? null : attachments(JSON.readTree(source.getAttachments())),
                source.getDistricts() == null ? null : districts(JSON.readTree(source.getDistricts()))));
    }

    /**
     * 수집이 저장한 공급유형 값. 모르는 값이면 null이다. GH의 '매입임대'는 재개발 단지 안의 임대분까지 부르는 이름이라, 집마다 신청하는
     * 매입임대인지 여기서 정하지 않고 null로 둔다.
     */
    private static RentalType rentalType(String stored) {
        if (stored == null) {
            return null;
        }
        try {
            RentalType type = RentalType.fromStoredValue(stored);
            return type == RentalType.PURCHASED_RENTAL ? null : type;
        }
        catch (IllegalArgumentException unknown) {
            return null;
        }
    }

    /** 원천 순서의 지구(이름이 빈 지구는 뺀다). 주소는 지구 소재지(지번)이고, 지구 모집호수는 단지 총 세대수가 아니라 넘기지 않는다. */
    private static List<ComplexHint> districts(JsonNode sourceDistricts) {
        List<ComplexHint> districts = new ArrayList<>();
        for (JsonNode district : sourceDistricts) {
            String name = district.path("name").asText("").strip();
            if (!name.isEmpty()) {
                districts.add(new ComplexHint(name, district.path("address").asText(null), null));
            }
        }
        return districts;
    }

    private static List<SourceAttachment> attachments(JsonNode sourceAttachments) {
        List<SourceAttachment> files = new ArrayList<>();
        for (JsonNode file : sourceAttachments) {
            files.add(new SourceAttachment(file.path("atchFileSn").asText() + ":" + file.path("atchFileDtlSn").asText(),
                    file.path("fileName").asText(), file.path("downloadUrl").asText()));
        }
        return files;
    }
}
