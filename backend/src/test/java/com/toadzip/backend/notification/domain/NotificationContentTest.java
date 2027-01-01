package com.toadzip.backend.notification.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class NotificationContentTest {

    @Test
    void 지역_알림은_지역명으로_새_공고를_알린다() {
        var content = NotificationContent.announcement("REGION", "11440", "서울특별시 마포구");

        assertThat(content.message()).isEqualTo("서울특별시 마포구에 새 공고가 올라왔어요.");
        assertThat(content.targetsRegion()).isTrue();
    }

    @Test
    void 단지_알림은_관심_단지_문구로_알린다() {
        var content = NotificationContent.announcement("COMPLEX", "7", "관심 단지");

        assertThat(content.message()).isEqualTo("관심 단지에 새 공고가 올라왔어요.");
        assertThat(content.targetsRegion()).isFalse();
    }

    @Test
    void 지역_푸시는_묶인_공고가_여럿이면_공고_수를_쓴다() {
        var content = NotificationContent.announcement("REGION", "11440", "서울특별시 마포구");

        assertThat(content.pushBody(2)).isEqualTo("서울특별시 마포구에 새 공고 2개가 올라왔어요. 알림 보관함에서 확인해 주세요.");
        assertThat(content.pushBody(1)).isEqualTo("서울특별시 마포구에 새 공고가 올라왔어요. 알림 보관함에서 확인해 주세요.");
    }

    @Test
    void 지원_가능한_공고_푸시는_새_공고가_아니라_지원_가능한_공고_수를_쓴다() {
        var content = NotificationContent.eligible("11440", "서울특별시 마포구");

        assertThat(content.pushBody(2)).isEqualTo("서울특별시 마포구에 내 조건에 맞는 공고 2개가 있어요. 알림 보관함에서 확인해 주세요.");
        assertThat(content.pushBody(1)).isEqualTo("서울특별시 마포구에 내 조건에 맞는 공고가 있어요. 알림 보관함에서 확인해 주세요.");
    }

    @Test
    void 지역이_아닌_푸시는_저장된_문구를_쓴다() {
        var content = new NotificationContent("SCHEDULE_REMINDER", "ANNOUNCEMENT", "20", "계약",
                "내일 계약 일정이 시작돼요.", null);

        assertThat(content.pushBody(3)).isEqualTo("내일 계약 일정이 시작돼요. 알림 보관함에서 확인해 주세요.");
    }

    @Test
    void 내용을_모르는_푸시는_관심_단지_기본_문구를_쓴다() {
        assertThat(NotificationContent.defaultPushBody()).isEqualTo("관심 단지에 새 공고가 올라왔어요. 알림 보관함에서 확인해 주세요.");
    }
}
