package com.toadzip.backend.search.domain;

public enum SearchType {
    ANNOUNCEMENT("공고"),
    COMPLEX("단지"),
    REGION("지역");

    private final String label;

    SearchType(String label) {
        this.label = label;
    }

    public String failureMessage() {
        return label + " 검색에 실패했습니다. 다시 시도해 주세요.";
    }
}
