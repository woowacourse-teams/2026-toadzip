package com.toadzip.backend.announcement.dto.request;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.toadzip.backend.datachange.exception.AdminDataInvalidException;

public interface RejectUnknownJsonFields {

    @JsonAnySetter
    default void rejectUnknownField(String name, Object value) {
        throw new AdminDataInvalidException("정의되지 않은 JSON 필드입니다: " + name);
    }
}
