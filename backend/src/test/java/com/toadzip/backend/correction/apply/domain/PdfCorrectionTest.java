package com.toadzip.backend.correction.apply.domain;

import static com.toadzip.backend.TestInstants.FIXED_NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toadzip.backend.correction.apply.domain.CorrectionSelections.Kind;
import com.toadzip.backend.housing.domain.Address;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.RentalType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;

class PdfCorrectionTest {

    private static final String SCHEMA = "admin-announcement-import/v1";
    private static final String KEPT = "공급표를 보내면 그 공급표에 없는 주택형·공급대상은 지우고, JSON에 없는 일정·첨부파일은 유지합니다. ";

    private static PdfCorrection.Document document(String schema, boolean hasSource, int schedules, int attachments,
            List<String> unresolved, BooleanSupplier withinSizeLimit) {
        return new PdfCorrection.Document(schema, hasSource, Collections.nCopies(schedules, new Object()),
                Collections.nCopies(attachments, new Object()), unresolved, withinSizeLimit);
    }

    private static PdfCorrection accepted(List<String> unresolved, boolean publishRequested, boolean published) {
        return PdfCorrection.of(document(SCHEMA, true, 0, 0, unresolved, () -> true), publishRequested, published);
    }

    private static void assertRejected(boolean hasSource, int schedules, int attachments, int unresolved,
            boolean withinSizeLimit, String reason) {
        var document = document(SCHEMA, hasSource, schedules, attachments, Collections.nCopies(unresolved, "a"),
                () -> withinSizeLimit);
        assertThatThrownBy(() -> PdfCorrection.of(document, false, false))
                .isInstanceOf(IllegalArgumentException.class).hasMessage(reason);
    }

    @Test
    void 스키마_버전과_출처가_있고_크기와_목록_개수가_한도_안이면_받는다() {
        var document = document(SCHEMA, true, 100, 100, Collections.nCopies(200, "a"), () -> true);

        assertThatCode(() -> PdfCorrection.of(document, false, false)).doesNotThrowAnyException();
    }

    @Test
    void 없는_목록은_비어_있는_것으로_보고_받는다() {
        var document = new PdfCorrection.Document(SCHEMA, true, null, null, null, () -> true);

        assertThat(PdfCorrection.of(document, false, false).warnings(false, List.of())).hasSize(1);
    }

    @Test
    void 스키마_버전이_다르면_크기를_재지_않고_거절한다() {
        AtomicBoolean measured = new AtomicBoolean();
        var document = document("other/v1", true, 0, 0, List.of(), () -> measured.getAndSet(true));

        assertThatThrownBy(() -> PdfCorrection.of(document, false, false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("admin-announcement-import/v1 형식의 공고 JSON을 넣어 주세요.");
        assertThat(measured).isFalse();
    }

    @Test
    void 크기_한도를_넘으면_출처가_없는_것보다_먼저_거절한다() {
        assertRejected(false, 0, 0, 0, false, "공고 JSON은 UTF-8 기준 1,000,000바이트 이하여야 합니다.");
    }

    @Test
    void 공식_출처가_없으면_거절한다() {
        assertRejected(false, 0, 0, 0, true, "공식 출처 source를 입력하세요.");
    }

    @Test
    void 일정_첨부는_100개_미확인_항목은_200개를_넘으면_거절한다() {
        assertRejected(true, 101, 0, 0, true, "공고 JSON 목록이 허용 개수를 초과합니다: 100");
        assertRejected(true, 0, 101, 0, true, "공고 JSON 목록이 허용 개수를 초과합니다: 100");
        assertRejected(true, 0, 0, 201, true, "공고 JSON 목록이 허용 개수를 초과합니다: 200");
    }

    @Test
    void 미확인_경로의_기본정보와_일정은_적용할_수_없다() {
        var correction = accepted(List.of("$.announcement.name", "schedules[1]"), false, false);

        var fields = correction.fields();
        fields.inputPath("name");
        assertThatThrownBy(() -> fields.verifyReadable("name", CorrectionFields.ValueShape.SINGLE))
                .hasMessage("미확인 항목은 적용할 수 없습니다: announcement.name");
        assertThatThrownBy(() -> correction.selections(Kind.SCHEDULE).input(List.of("a", "b"), 1))
                .hasMessage("미확인 일반 일정은 적용할 수 없습니다.");
    }

    @Test
    void 공개는_요청했고_아직_공개되지_않은_공고에만_한다() {
        assertThat(accepted(List.of(), true, false).publishes()).isTrue();
        assertThat(accepted(List.of(), true, true).publishes()).isFalse();
        assertThat(accepted(List.of(), false, false).publishes()).isFalse();
    }

    @Test
    void 공개하는_보정은_휴지통이_아닌_단지가_하나도_없으면_거절한다() {
        HousingComplex trashed = complex();
        trashed.moveToTrash(FIXED_NOW);
        var publishing = accepted(List.of(), true, false);

        assertThatThrownBy(() -> publishing.verifyPublishable(() -> List.of(trashed)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("공개하려면 주택형을 삭제되지 않은 단지에 연결해야 합니다.");
        assertThatCode(() -> publishing.verifyPublishable(() -> List.of(trashed, complex())))
                .doesNotThrowAnyException();
    }

    @Test
    void 공개하지_않는_보정은_단지를_읽지_않는다() {
        AtomicBoolean read = new AtomicBoolean();

        accepted(List.of(), false, false).verifyPublishable(() -> {
            read.set(true);
            return List.<HousingComplex>of();
        });

        assertThat(read).isFalse();
    }

    @Test
    void 바뀌는_값이_한_종류라도_있거나_게시_시각을_옮기거나_공개하면_변경_없음이_아니다() {
        var correction = accepted(List.of(), false, false);
        List<Object> one = List.of(new Object());
        var none = new PdfCorrection.Changes(null, List.of(), List.of(), List.of(), List.of(), List.of());

        assertThat(correction.unchanged(none, false)).isTrue();
        assertThat(List.of(
                new PdfCorrection.Changes("supply-token", List.of(), List.of(), List.of(), List.of(), List.of()),
                new PdfCorrection.Changes(null, one, List.of(), List.of(), List.of(), List.of()),
                new PdfCorrection.Changes(null, List.of(), one, List.of(), List.of(), List.of()),
                new PdfCorrection.Changes(null, List.of(), List.of(), one, List.of(), List.of()),
                new PdfCorrection.Changes(null, List.of(), List.of(), List.of(), one, List.of()),
                new PdfCorrection.Changes(null, List.of(), List.of(), List.of(), List.of(), one)))
                .allSatisfy(changes -> assertThat(correction.unchanged(changes, false)).isFalse());
        assertThat(correction.unchanged(none, true)).isFalse();
        assertThat(accepted(List.of(), true, false).unchanged(none, false)).isFalse();
    }

    @Test
    void 확인_토큰_값은_요청과_바뀌는_값과_공개_여부를_정해진_순서로_담고_공급표가_그대로면_빈_글자를_넣는다() {
        var fields = List.of("f"); var schedules = List.of("s"); var attachments = List.of("a");
        var types = List.of("t"); var renames = List.of("r");

        assertThat(accepted(List.of(), true, false).confirmationContents("request",
                new PdfCorrection.Changes(null, fields, schedules, attachments, types, renames)))
                .containsExactly("request", fields, schedules, attachments, "", types, true, renames);
        assertThat(accepted(List.of(), false, false).confirmationContents("request",
                new PdfCorrection.Changes("supply-token", fields, schedules, attachments, types, renames)))
                .containsExactly("request", fields, schedules, attachments, "supply-token", types, false, renames);
    }

    @Test
    void 이미_공개된_공고는_새_공고_알림을_만들지_않는다고_안내한다() {
        assertThat(accepted(List.of(), true, true).warnings(false, List.of()))
                .containsExactly(KEPT + "새 공고·신규 공고 알림을 만들지 않습니다.");
    }

    @Test
    void 미확정_공고를_공개하면_사용자에게_보이고_알림이_나간다고_안내한다() {
        assertThat(accepted(List.of(), true, false).warnings(false, List.of()))
                .containsExactly(KEPT + "미확정 공고를 공개합니다. 적용하면 사용자에게 보이고 신규 공고 알림이 나갑니다.");
    }

    @Test
    void 공개를_요청하지_않은_미확정_공고는_보이지_않는다고_안내한다() {
        assertThat(accepted(List.of(), false, false).warnings(false, List.of()))
                .containsExactly(KEPT + "미확정 공고입니다. 공개를 요청하지 않았으므로 적용해도 사용자에게 보이지 않습니다.");
    }

    @Test
    void 공개_상태_확인된_접수_일정_단지명_변경_미확인_항목_순으로_안내한다() {
        var correction = accepted(Arrays.asList((String) null), false, true);

        assertThat(correction.warnings(true, List.of("단지명을 바꿉니다: 가람"))).containsExactly(
                KEPT + "새 공고·신규 공고 알림을 만들지 않습니다.",
                "단지·순위별로 확인된 접수 일정은 유지합니다. JSON의 일반 일정은 해당 확인 기록을 대신하지 않습니다.",
                "단지명을 바꿉니다: 가람",
                "추출 자료에 미확인 항목이 있습니다. 미확인 값은 적용하지 말고 원문을 다시 확인하세요.");
    }

    private static HousingComplex complex() {
        return HousingComplex.create("두꺼비 행복주택", "source-complex-id", RentalType.HAPPY_HOUSING,
                Address.create("서울특별시 중구 세종대로 110", "1114010100100010000", "1114010100", "11", "11140",
                        new BigDecimal("37.5665"), new BigDecimal("126.9780")),
                500, AgencyCode.SH, LocalDate.of(2020, 6, 30), "개별난방", "아파트", "계단식", true, 420,
                "https://example.com/complex.png", 25);
    }
}
