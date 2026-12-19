package com.toadzip.backend.correction.extraction.domain;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.toadzip.backend.announcement.domain.RecruitmentType;
import com.toadzip.backend.housing.domain.RentalType;
import java.time.LocalDate;

/**
 * 작업을 넣을 때 Python 워커에 함께 주는 입력 스냅숏(ai_jobs.input). 워커는 도메인 테이블을 읽지 않는다.
 * 형식은 ai-worker/contract/announcement-pdf-extraction/input.example.json과 같아야 한다. 공급행은 공고문 PDF에서만 읽으므로 기관 공급
 * 원천 행은 담지 않는다. 이전에 넣은 작업의 입력에는 그 행(sourceSupplyRows)이 남아 있어, 모르는 필드는 읽지 않고 넘긴다.
 *
 * @param rentalType 작업을 넣을 때 공고의 임대유형. 워커가 형명 끝 신청자 표기('29 (주거약자)')를 공급대상으로 나눌 때 표기 없는 줄을
 *                   '일반'(국민임대·영구임대)으로 부를지 정한다. 이 필드가 생기기 전에 넣은 작업에는 없다.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PdfExtractionInput(@JsonInclude(Include.NON_NULL) RentalType rentalType,
        @JsonInclude(Include.NON_NULL) Publication publication) {

    public enum PublicationMode { OFF, SHADOW, APPLY }

    /**
     * 자동 공개 판정에 쓰는 공고 스냅숏. rentalType부터 winnerAnnouncementDate까지는 작업을 넣을 때 공고가 가진 수집값이고 없으면 null이다.
     * 워커는 수집값이 있는 유형은 원문 대조 모델에 묻지 않는다. 날짜는 PDF에서 읽은 값이 수집값과 같을 때만 묻지 않고, 수집값이 없거나
     * 다르면 PDF 날짜를 원문에 물어 확인한다.
     */
    public record Publication(long attachmentId, long announcementVersion, String title, PublicationMode mode,
            RentalType rentalType, RecruitmentType recruitmentType, LocalDate applicationStartDate,
            LocalDate applicationEndDate, LocalDate winnerAnnouncementDate) { }
}
