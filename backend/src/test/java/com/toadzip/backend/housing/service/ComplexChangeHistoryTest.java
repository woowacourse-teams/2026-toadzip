package com.toadzip.backend.housing.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.toadzip.backend.datachange.domain.AdminDataChange;
import com.toadzip.backend.datachange.repository.AdminDataChangeRepository;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

class ComplexChangeHistoryTest {

    private final AdminDataChangeRepository changes = mock(AdminDataChangeRepository.class);
    private final ComplexChangeHistory history = new ComplexChangeHistory(changes, JsonMapper.builder().build());

    @Test
    void 이미_JSON으로_만든_문자열은_따옴표_문자열로_저장되지_않게_거절한다() {
        assertThrows(IllegalArgumentException.class,
                () -> history.record(1L, "UPDATE", "admin", "{\"name\":\"46A\"}", Map.of("name", "59B")));
        assertThrows(IllegalArgumentException.class,
                () -> history.record(1L, "UPDATE", "admin", Map.of("name", "46A"), "{\"name\":\"59B\"}", null));
        verifyNoInteractions(changes);
    }

    @Test
    void 값_객체는_JSON으로_남긴다() {
        history.record(1L, "UPDATE", "admin", Map.of("name", "46A"), Map.of("name", "59B"));

        var saved = ArgumentCaptor.forClass(AdminDataChange.class);
        verify(changes).save(saved.capture());
        assertThat(saved.getValue().getBeforeValue()).isEqualTo("{\"name\":\"46A\"}");
        assertThat(saved.getValue().getAfterValue()).isEqualTo("{\"name\":\"59B\"}");
    }
}
