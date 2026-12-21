package com.toadzip.backend.correction.automation.configuration;

import com.toadzip.backend.correction.extraction.domain.PdfExtractionInput.PublicationMode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** 공고 자동 실행(수집·PDF 추출)과 자동 공개 설정. */
@Validated
@ConfigurationProperties(prefix = "announcement")
public record AnnouncementAutomationProperties(
        @NotNull @Valid AutoRun autoRun,
        @NotNull @Valid PdfPublication pdfPublication,
        @NotNull @Valid PdfAutoExtraction pdfAutoExtraction
) {

    /** @param enabled 관리자가 스위치를 한 번도 바꾸지 않았을 때 쓰는 기본값 */
    public record AutoRun(@NotNull Boolean enabled) {
    }

    public record PdfPublication(@NotNull PublicationMode mode) {
    }

    /** @param maxInFlight 동시에 진행 중인 서버 추출 작업 상한 */
    public record PdfAutoExtraction(@NotNull Integer maxInFlight) {
    }
}
