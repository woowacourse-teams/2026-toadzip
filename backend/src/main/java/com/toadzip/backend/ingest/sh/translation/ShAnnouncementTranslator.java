package com.toadzip.backend.ingest.sh.translation;

import com.toadzip.backend.announcement.domain.AgencyAnnouncementSnapshot;
import com.toadzip.backend.announcement.domain.SourceKey;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.ingest.domain.SourceAttachment;
import com.toadzip.backend.ingest.refinement.domain.AgencyAnnouncementTranslation;
import com.toadzip.backend.ingest.refinement.domain.RevisionRule.Marker;
import com.toadzip.backend.ingest.refinement.domain.RevisionRule;
import com.toadzip.backend.ingest.refinement.service.AgencyAnnouncementTranslator;
import com.toadzip.backend.ingest.sh.collection.domain.ShAnnouncementSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * SH 게시글을 공고 값으로 번역한다. 원천만 보고 기존 공고 값을 넣지 않으며, 원천에 없는 값은 null(모름)이다. 본문이 있을 때만
 * 접수기간·당첨자 발표일 후보를 읽고, 공급유형·모집유형·정정 사유는 SH 게시판이 주지 않는다.
 */
@Component
@RequiredArgsConstructor
public class ShAnnouncementTranslator implements AgencyAnnouncementTranslator<ShAnnouncementSource> {

    /**
     * SH 게시판은 공고명 앞의 `(수정)`, `[수정]`, `[정정]`과 뒤의 `(정정)`, `(수정)`, `(수정-…)`으로 정정만 표시한다. 원공고는 90일 안에서
     * 찾는다.
     */
    public static final RevisionRule REVISION_RULE = new RevisionRule(List.of(
            Marker.correction("^\\s*[(\\[](수정|정정)[)\\]]\\s*"),
            Marker.correction("\\s*\\((정정|수정(-[^)]*)?)\\)\\s*$")), 90);

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final ShAnnouncementBodyParser bodyParser;

    @Override
    public AgencyCode agency() {
        return AgencyCode.SH;
    }

    @Override
    public RevisionRule revisionRule() {
        return REVISION_RULE;
    }

    @Override
    public Optional<AgencyAnnouncementTranslation> translate(ShAnnouncementSource source) {
        List<String> fingerprintValues = new ArrayList<>(List.of(String.valueOf(source.getTitle()),
                String.valueOf(source.getRegisteredDate()), String.valueOf(source.getOriginalUrl())));
        AgencyAnnouncementSnapshot.Schedule schedule = null;
        if (source.getBodyText() != null) {
            ShAnnouncementBodyValues values = bodyParser.parse(source.getBodyText());
            schedule = new AgencyAnnouncementSnapshot.Schedule(values.applicationStartDate(),
                    values.applicationEndDate(), values.winnerAnnouncementDate());
            fingerprintValues.addAll(List.of(String.valueOf(values.applicationStartDate()),
                    String.valueOf(values.applicationEndDate()), String.valueOf(values.winnerAnnouncementDate())));
        }
        AgencyAnnouncementSnapshot snapshot = new AgencyAnnouncementSnapshot(source.getTitle(),
                source.getRegisteredDate(), source.getOriginalUrl(), null, null, schedule, null, fingerprintValues);
        // 공고 단지는 본문에 원천이 없어 힌트를 주지 않는다(PDF 보정에 맡긴다).
        return Optional.of(new AgencyAnnouncementTranslation(SourceKey.parse(source.getSourceKey()), snapshot,
                source.getAttachments() == null ? null : attachments(JSON.readTree(source.getAttachments())),
                null));
    }

    private static List<SourceAttachment> attachments(JsonNode sourceAttachments) {
        List<SourceAttachment> files = new ArrayList<>();
        for (JsonNode file : sourceAttachments) {
            files.add(new SourceAttachment(file.path("brdId").asText() + ":" + file.path("fileSeq").asText(),
                    file.path("oriFileNm").asText(), file.path("downloadUrl").asText()));
        }
        return files;
    }
}
