package com.toadzip.backend.ingest.refinement.domain;

/**
 * 기관 원천이 알려 준 준비 단지 힌트. 주소는 원천이 준 표기 그대로다(LH 상세는 도로명 주소, GH 지구는 소재지 지번). 원천에 없는 값은
 * null이다. 힌트로 제품 단지를 고르는 기준은 기관마다 달라 기관의 단지 연결기가 정한다.
 */
public record ComplexHint(String name, String address, Integer totalHouseholdCount) {
}
