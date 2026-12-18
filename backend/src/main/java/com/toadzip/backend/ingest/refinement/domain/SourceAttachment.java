package com.toadzip.backend.ingest.refinement.domain;

/**
 * 기관 게시판 원천의 첨부 하나. 번역기가 원천에서 읽고, 정제가 공고문(PDF)으로 붙인다.
 *
 * @param identifier 원천 첨부 식별자. 같은 첨부를 한 번만 붙이는 기준이다.
 */
public record SourceAttachment(String identifier, String fileName, String url) {
}
