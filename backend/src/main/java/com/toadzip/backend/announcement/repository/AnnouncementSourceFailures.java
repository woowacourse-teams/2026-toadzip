package com.toadzip.backend.announcement.repository;

/**
 * 공고 원천에 남은 수집·정제 실패 기록. 실패를 기록하는 쪽이 구현하고, 공고를 원문 기준으로 맞춘 관리자 보정이
 * 그 공고에 남은 실패를 해결로 바꿀 때 쓴다.
 */
public interface AnnouncementSourceFailures {

    void resolveByAdmin(String sourceAnnouncementIdentifier, String actor);
}
