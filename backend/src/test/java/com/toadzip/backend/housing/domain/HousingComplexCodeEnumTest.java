package com.toadzip.backend.housing.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

class HousingComplexCodeEnumTest {

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void 요청_본문의_난방_건물_복도유형은_정식_코드만_읽는다() {
        assertThat(json.readValue("\"INDIVIDUAL\"", HeatingType.class)).isEqualTo(HeatingType.INDIVIDUAL);
        assertThat(json.readValue("\"APARTMENT\"", BuildingType.class)).isEqualTo(BuildingType.APARTMENT);
        assertThat(json.readValue("\"STAIR\"", CorridorType.class)).isEqualTo(CorridorType.STAIR);
    }

    @Test
    void 요청_본문에_옛_한글_저장값이_오면_거절한다() {
        assertThatThrownBy(() -> json.readValue("\"개별난방\"", HeatingType.class))
                .isInstanceOf(JacksonException.class);
        assertThatThrownBy(() -> json.readValue("\"아파트\"", BuildingType.class))
                .isInstanceOf(JacksonException.class);
        assertThatThrownBy(() -> json.readValue("\"계단식\"", CorridorType.class))
                .isInstanceOf(JacksonException.class);
    }
}
