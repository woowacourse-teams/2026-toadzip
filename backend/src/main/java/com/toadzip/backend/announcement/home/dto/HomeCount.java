package com.toadzip.backend.announcement.home.dto;

/** 공고 단지 하나가 주택목록으로 모집하는 집 수. */
public record HomeCount(long announcementComplexId, long homes) { }
