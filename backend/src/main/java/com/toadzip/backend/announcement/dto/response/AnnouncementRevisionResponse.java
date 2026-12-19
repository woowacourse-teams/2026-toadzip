package com.toadzip.backend.announcement.dto.response;

/**
 * 공식 근거로 확인한 정정 공고 연결.
 *
 * @param previousSourceKey 이전 공고가 따르던 원천 키(`LH:{공고 ID}` 등). 이전 공고가 기관 원천이 아니면 null이다.
 * @param correctedSourceKey 이 공고가 따르는 원천 키
 */
public record AnnouncementRevisionResponse(
        long previousAnnouncementId,
        String previousSourceKey,
        String correctedSourceKey,
        String evidenceUrl
) {
}
