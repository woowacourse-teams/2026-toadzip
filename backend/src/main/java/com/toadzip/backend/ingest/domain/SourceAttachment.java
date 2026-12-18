package com.toadzip.backend.ingest.domain;

/** 기관 게시판 원천이 알려 준 첨부 하나. 식별자는 원천 첨부 식별자이고, 번역이 만들고 정제가 공고에 붙인다. */
public record SourceAttachment(String identifier, String fileName, String url) {
}
