package com.toadzip.backend.announcement.home.dto;

/** 매입임대 건물의 공개 목록에 있는 건물 하나. totalHouseholdCount는 이 건물의 임대 세대수이고 모르면 null이다. */
public record KnownBuilding(String roadAddress, String pnu, Integer totalHouseholdCount) {
}
