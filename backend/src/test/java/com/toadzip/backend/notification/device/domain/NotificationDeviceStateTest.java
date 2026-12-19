package com.toadzip.backend.notification.device.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class NotificationDeviceStateTest {
    private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final Instant CONSENTED = Instant.parse("2026-10-01T00:00:00Z");
    private static final Instant NOW = Instant.parse("2026-10-13T00:00:00Z");

    @Test
    void 지금_연결과_같은_버전을_기대하면_충돌이_아니다() {
        assertThat(NotificationDeviceState.conflictsWith(Optional.of(device(1L, "fid", 3, true, false)), 3L)).isFalse();
    }

    @Test
    void 지금_연결과_다른_버전이나_버전_없이_요청하면_충돌이다() {
        var current = Optional.of(device(1L, "fid", 3, true, false));

        assertThat(NotificationDeviceState.conflictsWith(current, 2L)).isTrue();
        assertThat(NotificationDeviceState.conflictsWith(current, null)).isTrue();
    }

    @Test
    void 처음_등록하는_기기는_버전을_기대하면_충돌이다() {
        assertThat(NotificationDeviceState.conflictsWith(Optional.empty(), null)).isFalse();
        assertThat(NotificationDeviceState.conflictsWith(Optional.empty(), 1L)).isTrue();
    }

    @Test
    void 처음_등록한_기기는_버전_1로_켠다() {
        assertThat(NotificationDeviceState.firstRegistration(ID, 1L, "fid", NOW, "MAC", "CHROME"))
                .isEqualTo(new NotificationDeviceState(ID, 1L, "fid", 1, true, NOW, false, "MAC", "CHROME"));
    }

    @Test
    void 같은_사용자가_같은_fid로_켜둔_연결은_버전과_동의_시각을_이어쓴다() {
        var reregistered = device(1L, "fid", 3, true, false).reregister(1L, "fid", NOW, "IOS", "SAFARI");

        assertThat(reregistered)
                .isEqualTo(new NotificationDeviceState(ID, 1L, "fid", 3, true, CONSENTED, false, "IOS", "SAFARI"));
    }

    @Test
    void 다른_사용자나_다른_fid나_꺼진_연결은_버전을_올리고_새로_동의받는다() {
        assertThat(device(2L, "fid", 3, true, false).reregister(1L, "fid", NOW, "MAC", "CHROME"))
                .isEqualTo(new NotificationDeviceState(ID, 1L, "fid", 4, true, NOW, false, "MAC", "CHROME"));
        assertThat(device(1L, "old", 3, true, false).reregister(1L, "fid", NOW, "MAC", "CHROME").bindingVersion())
                .isEqualTo(4);
        assertThat(device(1L, "fid", 3, false, true).reregister(1L, "fid", NOW, "MAC", "CHROME").bindingVersion())
                .isEqualTo(4);
    }

    @Test
    void 이미_끈_연결은_같은_버전이나_직전_버전의_끄기를_성공으로_본다() {
        var disabled = device(1L, "fid", 4, false, false);

        assertThat(disabled.isDisabledBy(1L, 4)).isTrue();
        assertThat(disabled.isDisabledBy(1L, 3)).isTrue();
        assertThat(disabled.isDisabledBy(1L, 2)).isFalse();
        assertThat(disabled.isDisabledBy(1L, 5)).isFalse();
    }

    @Test
    void 다른_사용자의_연결이나_켜져_있거나_로그인_뒤_재개할_연결은_끈_것으로_보지_않는다() {
        assertThat(device(2L, "fid", 4, false, false).isDisabledBy(1L, 4)).isFalse();
        assertThat(device(1L, "fid", 4, true, false).isDisabledBy(1L, 4)).isFalse();
        assertThat(device(1L, "fid", 4, false, true).isDisabledBy(1L, 4)).isFalse();
    }

    @Test
    void 다른_사용자의_기기는_켜져_있어도_내_수신이나_재개로_보지_않는다() {
        var others = device(2L, "fid", 4, true, true);

        assertThat(others.isOwnedBy(1L)).isFalse();
        assertThat(others.receivesFor(1L)).isFalse();
        assertThat(others.resumesAfterLoginFor(1L)).isFalse();
        assertThat(others.receivesFor(2L)).isTrue();
        assertThat(others.resumesAfterLoginFor(2L)).isTrue();
    }

    private static NotificationDeviceState device(long user, String fid, long version, boolean enabled,
            boolean resumeAfterLogin) {
        return new NotificationDeviceState(ID, user, fid, version, enabled, CONSENTED, resumeAfterLogin, "MAC", "CHROME");
    }
}
