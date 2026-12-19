package com.toadzip.backend.correction.extraction.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.announcement.domain.RecruitmentType;
import com.toadzip.backend.correction.extraction.domain.PdfExtractionInput;
import com.toadzip.backend.correction.extraction.dto.AnnouncementPdfExtraction;
import com.toadzip.backend.housing.domain.RentalType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.json.JsonTest;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Python AI 워커와 주고받는 ai_jobs JSON이 저장소의 계약 예시(ai-worker/contract)와 같은 형식인지 확인한다.
 * 서비스가 쓰는 것과 같은 Spring 설정 ObjectMapper로 쓴다.
 */
@JsonTest
class PdfExtractionContractTest {
    private static final Path CONTRACT = Path.of("../ai-worker/contract/announcement-pdf-extraction");

    @Autowired
    private ObjectMapper mapper;

    @Test
    void 작업_입력_스냅숏은_계약_예시와_같은_JSON으로_쓰고_다시_읽는다() throws Exception {
        var input = new PdfExtractionInput(RentalType.HAPPY_HOUSING,
                new PdfExtractionInput.Publication(3301, 4, "인천부평 행복주택 입주자 모집",
                        PdfExtractionInput.PublicationMode.SHADOW, RentalType.HAPPY_HOUSING, RecruitmentType.NEW,
                        LocalDate.of(2026, 11, 3), LocalDate.of(2026, 11, 5), null));

        String example = Files.readString(CONTRACT.resolve("input.example.json"));
        assertThat(mapper.readTree(mapper.writeValueAsString(input))).isEqualTo(mapper.readTree(example));
        assertThat(mapper.readValue(example, PdfExtractionInput.class)).isEqualTo(input);
    }

    @Test
    void 수집값이_없던_때에_넣은_작업의_입력도_읽는다() throws Exception {
        String queued = """
                {"sourceSupplyRows": [],
                 "publication": {"attachmentId": 3301, "announcementVersion": 4, "title": "공고", "mode": "APPLY"}}
                """;

        assertThat(mapper.readValue(queued, PdfExtractionInput.class).publication()).isEqualTo(
                new PdfExtractionInput.Publication(3301, 4, "공고", PdfExtractionInput.PublicationMode.APPLY,
                        null, null, null, null, null));
    }

    @Test
    void 기관_공급_원천_행이_든_이전_입력도_그_행을_버리고_읽는다() throws Exception {
        // 공급 원천 행을 입력에서 빼기 전에 넣은 작업이 큐에 남아 있다. 모르는 필드에 엄격한 설정에서도 읽어야 한다.
        var strict = JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
        String queued = """
                {"sourceSupplyRows": [{"source": "LH", "order": 0, "rowIdentifier": "LH:2015122300018207:SUPPLY:0",
                    "complexLabel": "인천부평(도시재생뉴딜) 행복주택", "typeName": "16A(대학생/청년)", "exclusiveArea": "16.37",
                    "supplyArea": "27.6384", "suppliedUnitCount": "78", "totalUnitCount": "78"}],
                 "rentalType": "HAPPY_HOUSING",
                 "publication": {"attachmentId": 3301, "announcementVersion": 4, "title": "공고", "mode": "APPLY",
                    "applicationEndDate": "2026-11-05"}}
                """;

        assertThat(strict.readValue(queued, PdfExtractionInput.class)).isEqualTo(new PdfExtractionInput(
                RentalType.HAPPY_HOUSING, new PdfExtractionInput.Publication(3301, 4, "공고",
                        PdfExtractionInput.PublicationMode.APPLY, null, null, null, LocalDate.of(2026, 11, 5), null)));
    }

    @Test
    void 워커가_쓰는_결과_예시를_모르는_필드_없이_읽는다() throws Exception {
        var strict = JsonMapper.builder()
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
                .enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES)
                .build();

        String example = Files.readString(CONTRACT.resolve("result.example.json"));
        AnnouncementPdfExtraction result = strict.readValue(example, AnnouncementPdfExtraction.class);

        assertThat(mapper.readValue(example, AnnouncementPdfExtraction.class)).isEqualTo(result);

        assertThat(result.json()).startsWith("{\"data\"");
        assertThat(result.pages()).isEqualTo(IntStream.rangeClosed(1, 35).boxed().toList());
        assertThat(result.totalPages()).isEqualTo(35);
        assertThat(result.warnings()).hasSize(1);
        assertThat(result.usage()).isEqualTo(new AnnouncementPdfExtraction.Usage(9000, 3000, 500));
    }
}
