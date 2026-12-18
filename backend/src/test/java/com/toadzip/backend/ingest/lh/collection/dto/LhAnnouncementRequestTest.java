package com.toadzip.backend.ingest.lh.collection.dto;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class LhAnnouncementRequestTest {

    @Test
    @DisplayName("조회 조건으로 외부 API 파라미터와 요청 설명을 만든다")
    void buildsQueryParametersAndDescription() {
        var request = new LhAnnouncementRequest("100", "03", "06", "06", "063");

        assertThat(request.panId()).isEqualTo("100");
        assertThat(request.query().parameters()).containsEntry("PAN_ID", "100").containsEntry("AIS_TP_CD", "06")
                .doesNotContainKeys("PG_SZ", "PAGE");
        assertThat(request.requestDescription()).isEqualTo(
                "PAN_ID=100&CCR_CNNT_SYS_DS_CD=03&UPP_AIS_TP_CD=06"
                        + "&SPL_INF_TP_CD=063&AIS_TP_CD=06&COLLECTION_VERSION=6"
        );
    }
}
