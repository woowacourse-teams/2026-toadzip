package com.toadzip.backend.announcement.home.dto;

/** 주택군 하나에 저장해 둔 예비입주자 모집인원. */
public record SavedReserve(String groupName, int count) { }
