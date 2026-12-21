package com.toadzip.backend.announcement.domain;

/** 공고가 사용자에게 공개됐다. 공개한 트랜잭션 안에서 발행하고, 그 트랜잭션이 커밋될 때만 뒤따르는 일(새 공고 알림)이 일어난다. */
public record AnnouncementPublished(Announcement announcement) {
}
