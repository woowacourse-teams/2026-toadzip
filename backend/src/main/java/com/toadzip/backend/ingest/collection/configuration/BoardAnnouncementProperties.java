package com.toadzip.backend.ingest.collection.configuration;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** @param refetchAfter 목록 값이 그대로여도 게시판 공고 상세를 다시 받는 기한 */
@ConfigurationProperties(prefix = "ingest.board-announcement")
public record BoardAnnouncementProperties(@DefaultValue("7d") Duration refetchAfter) {
}
