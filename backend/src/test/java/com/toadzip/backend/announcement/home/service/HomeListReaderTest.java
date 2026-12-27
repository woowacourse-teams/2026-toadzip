package com.toadzip.backend.announcement.home.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.toadzip.backend.announcement.home.XlsxFixture;
import com.toadzip.backend.announcement.home.dto.HomeList;
import com.toadzip.backend.datachange.exception.AdminDataInvalidException;
import com.toadzip.backend.housing.domain.BuildingType;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** 지역본부마다 다른 공급주택목록 엑셀의 모양. 값은 실제 목록의 표기를 줄인 것이다. */
class HomeListReaderTest {

    private final HomeListReader reader = new HomeListReader();

    @Test
    void 주택군과_순위별_금액이_있는_목록을_읽는다() {
        HomeList list = reader.read(XlsxFixture.sheet()
                .row("2026년 청년 매입임대 공급주택목록")
                .row(null, null, null, null, null, null, null, "청년 1순위", null, "청년 2, 3순위", null)
                .row("주택군\n이름", "주소", "동", "호", "전용\n면적", "방수", "승강기\n유무", "임대\n보증금", "월\n임대료", "임대보증금", "월임대료")
                .row("대구 동구", "대구광역시 동구 안심로 477 (괴전동,안심역 서원 프레시빌)", 103, 1402, 71.838499999999996, 2, "Y",
                        1000000, 143560, 2000000, 174250)
                .row("대구\n동구", "대구광역시 동구 안심로 477 (괴전동,안심역 서원 프레시빌)", 103, "1/1510", 59.97, 3, "Y",
                        1000000, 150000, 2000000, 180000)
                .merge("A1:K1").merge("H2:I2").merge("J2:K2").bytes());

        assertThat(list.groups()).containsExactly("대구 동구");
        assertThat(list.leaseColumns()).containsExactly("청년 1순위", "청년 2, 3순위");
        assertThat(list.buildings()).containsExactly(
                new HomeList.Building("대구광역시 동구 안심로 477", "안심역 서원 프레시빌", null, true));
        assertThat(list.homes()).extracting(HomeList.Home::unitNumber).containsExactly("1402", "1/1510");
        HomeList.Home first = list.homes().getFirst();
        assertThat(first.buildingDong()).isEqualTo("103");
        assertThat(first.exclusiveArea()).isEqualTo(new BigDecimal("71.8385"));
        assertThat(first.leases()).containsExactly(
                new HomeList.Lease(0, new BigDecimal("1000000"), new BigDecimal("143560"), null, null, null),
                new HomeList.Lease(1, new BigDecimal("2000000"), new BigDecimal("174250"), null, null, null));
    }

    @Test
    void 두_줄에_걸친_머리글과_무보증_월세를_읽는다() {
        HomeList list = reader.read(XlsxFixture.sheet()
                .row("공급형", "주소", "호", "면적(㎡)", null, "임대조건(원)", null, null, null)
                .row(null, null, null, "전용", "공용", "임대보증금", "월임대료", "무보증월세여부", "무보증전환임대료")
                .row("2형", "인천광역시 계양구 안남로490번길 3 희망타운", 201, 59.97, 12.3, 7654000, 198410, "O", 235730)
                .row("1형", "인천광역시 미추홀구 비룡길42번길 21", 101, 29.5, 10, 2507000, 48530, "N", 0)
                .merge("A1:A2").merge("B1:B2").merge("C1:C2").merge("D1:E1").merge("F1:I1").bytes());

        assertThat(list.groups()).isEmpty();
        assertThat(list.leaseColumns()).containsExactly("");
        assertThat(list.buildings()).extracting(HomeList.Building::name).containsExactly("희망타운", "비룡길42번길 21");
        assertThat(list.homes()).extracting(HomeList.Home::unitTypeName).containsExactly("2형", "1형");
        assertThat(list.homes()).extracting(home -> home.leases().getFirst().noDepositMonthlyRent())
                .as("무보증 월세를 고를 수 없는 집의 0원은 금액이 아니다").containsExactly(new BigDecimal("235730"), null);
    }

    @Test
    void 정해지지_않은_금액은_비우고_주택유형과_시도를_채운다() {
        HomeList list = reader.read(XlsxFixture.sheet()
                .row("지역", "주소", "호", "주택유형", "성별", "임대보증금", "월임대료")
                .row("서울특별시", "중구 세종대로 110", 201, "오피스텔", "여성전용", "임대조건 산정중", null)
                .row("제주", " 제주시 산천단동3길 8-4", 401, "다가구주택", "무관", null, null)
                .merge("F2:G3").bytes());

        assertThat(list.homes()).allSatisfy(home -> assertThat(home.leases()).isEmpty());
        assertThat(list.homes()).extracting(HomeList.Home::genderLimit).containsExactly("여성전용", null);
        assertThat(list.buildings()).extracting(HomeList.Building::address)
                .containsExactly("서울특별시 중구 세종대로 110", "제주특별자치도 제주시 산천단동3길 8-4");
        assertThat(list.buildings()).extracting(HomeList.Building::buildingType)
                .containsExactly(BuildingType.OFFICETEL, BuildingType.ETC);
    }

    @Test
    void 월임대료_열이_없는_전세_목록만_월세를_0원으로_읽는다() {
        XlsxFixture jeonse = XlsxFixture.sheet().row("비분양전환형 든든전세주택 공급대상주택 목록")
                .row("주소", "호", "임대보증금")
                .row("경상남도 양산시 물금읍 서남3길 15", 201, 100000000)
                .row("경상남도 양산시 물금읍 서남3길 15", 202, "산정중");
        List<HomeList.Home> homes = reader.read(jeonse.bytes()).homes();
        assertThat(homes.getFirst().leases()).extracting(HomeList.Lease::rentalDeposit, HomeList.Lease::monthlyRent)
                .containsExactly(tuple(BigDecimal.valueOf(100000000), BigDecimal.ZERO));
        assertThat(homes.getLast().leases()).isEmpty();

        XlsxFixture unknown = XlsxFixture.sheet().row("매입임대주택 공급대상주택 목록").row("주소", "호", "임대보증금")
                .row("경상남도 양산시 물금읍 서남3길 15", 201, 100000000);
        assertThat(reader.read(unknown.bytes()).homes().getFirst().leases()).extracting(HomeList.Lease::monthlyRent)
                .containsExactly((BigDecimal) null);
    }

    @Test
    void 건물_이름_끝의_동은_동_칸이_비었을_때_동으로_읽는다() {
        HomeList list = reader.read(XlsxFixture.sheet()
                .row("주소", "동", "호", "임대보증금")
                .row("경상북도 구미시 인동31길 27-8(인의동) (988-1) 천수빌A동", null, 201, 1)
                .row("경상북도 구미시 인동31길 27-8(인의동) (988-1) 천수빌B동", null, 201, 1).bytes());

        assertThat(list.buildings()).extracting(HomeList.Building::name).containsExactly("천수빌");
        assertThat(list.homes()).extracting(HomeList.Home::buildingDong).containsExactly("A", "B");
    }

    @Test
    void 시군구가_다르면_도로명과_건물번호가_같아도_다른_건물이다() {
        HomeList list = reader.read(XlsxFixture.sheet()
                .row("주소", "호", "임대보증금")
                .row("경기도 수원시 팔달구 중앙로 10", 201, 1)
                .row("경기도 안산시 단원구 중앙로 10", 201, 1).bytes());

        assertThat(list.buildings()).hasSize(2);
    }

    @Test
    void 집이_조용히_빠지지_않게_읽지_못한_줄이_있으면_파일을_거절한다() {
        XlsxFixture header = XlsxFixture.sheet().row("주소", "호", "임대보증금");
        assertInvalid(header, "집이 없습니다");
        assertInvalid(header.row("경기도 수원시 팔달구 중앙로 10", 201, 1).row("경기도 수원시 팔달구 중앙로 10", 201, 2),
                "3행: 같은 집이 두 번");
        assertInvalid(XlsxFixture.sheet().row("주소", "호").row("경기도 수원시 어딘가", 201), "2행: 도로명주소");
        assertInvalid(XlsxFixture.sheet().row("주소", "호").row("경기도 수원시 팔달구 중앙로 10", null), "2행: 호가 비어");
        assertInvalid(XlsxFixture.sheet().row("주택군", "주소", "호").row("수원시", "경기도 수원시 팔달구 중앙로 10", 201)
                .row(null, "경기도 수원시 팔달구 중앙로 10", 202), "주택군이 비어");
    }

    @Test
    void 읽지_못한_시트가_섞여_있으면_그_시트의_집을_빼고_읽지_않고_거절한다() {
        XlsxFixture list = XlsxFixture.sheet().row("주소", "호").row("경기도 수원시 팔달구 중앙로 10", 201);
        String second = "<worksheet><sheetData><row r=\"1\"><c r=\"A1\" t=\"inlineStr\"><is><t>%s</t></is></c></row></sheetData></worksheet>";

        assertThatThrownBy(() -> reader.read(list.bytes(second.formatted("소재지"))))
                .isInstanceOf(AdminDataInvalidException.class).hasMessageContaining("읽지 못한 시트");
        assertThat(reader.read(list.bytes(second.formatted(" "))).homes()).as("빈 시트는 괜찮다").hasSize(1);
    }

    @Test
    void 이름이_같은_금액_열이_둘이면_뒤쪽_금액을_버리지_않고_거절한다() {
        XlsxFixture list = XlsxFixture.sheet().row(null, null, "청년", null, null, null, "신혼부부", null, null, null)
                .row(null, null, "1순위", null, "2순위", null, "1순위", null, "2순위", null)
                .row("주소", "호", "임대보증금", "월임대료", "임대보증금", "월임대료", "임대보증금", "월임대료", "임대보증금", "월임대료")
                .row("경기도 수원시 팔달구 중앙로 10", 201, 1, 2, 3, 4, 5, 6, 7, 8)
                .merge("C1:F1").merge("G1:J1").merge("C2:D2").merge("E2:F2").merge("G2:H2").merge("I2:J2");
        assertInvalid(list, "1순위 임대보증금 열이 두 개");

        HomeList merged = reader.read(XlsxFixture.sheet().row("주소", "호", "임대보증금", null, "월임대료")
                .row("경기도 수원시 팔달구 중앙로 10", 201, 1000000, null, 50000).merge("C1:D1").bytes());
        assertThat(merged.homes().getFirst().leases()).as("머리글 한 칸을 두 열에 걸쳐 병합한 것은 열 하나다")
                .containsExactly(new HomeList.Lease(0, new BigDecimal(1000000), new BigDecimal(50000), null, null, null));
    }

    @Test
    void 전세라고_적힌_목록도_알아보지_못한_임대료_열이_있으면_월세를_0원으로_적지_않고_거절한다() {
        assertInvalid(XlsxFixture.sheet().row("신혼부부매입임대Ⅱ(전세형) 공급대상주택 목록").row("주소", "호", "임대보증금", "월 임대료(원/월)")
                .row("경상남도 양산시 물금읍 서남3길 15", 201, 100000000, 128110), "월 임대료(원/월)");
    }

    @Test
    void 주소_뒤에_괄호_없이_적은_법정동은_건물_이름과_동이_아니다() {
        HomeList list = reader.read(XlsxFixture.sheet().row("주소", "호").row("광주광역시 광산구 목련로 5, 신가동", 201)
                .row("광주광역시 광산구 목련로 7 우리빌가동", 201).bytes());
        assertThat(list.buildings()).extracting(HomeList.Building::name).containsExactly("목련로 5", "우리빌");
        assertThat(list.homes()).extracting(HomeList.Home::buildingDong).containsExactly("", "가");
    }

    @Test
    void 주택목록이_아니거나_믿을_수_없는_파일은_거절한다() {
        assertThatThrownBy(() -> reader.read("엑셀 아님".getBytes())).isInstanceOf(AdminDataInvalidException.class);
        assertThatThrownBy(() -> reader.read(XlsxFixture.sheet().row("이름", "금액").bytes()))
                .isInstanceOf(AdminDataInvalidException.class).hasMessageContaining("주택목록을 찾지 못했습니다");
        String entity = "<!DOCTYPE x [<!ENTITY secret SYSTEM \"file:///etc/hosts\">]><worksheet><sheetData><row r=\"1\">"
                + "<c r=\"A1\" t=\"inlineStr\"><is><t>&secret;</t></is></c></row></sheetData></worksheet>";
        assertThatThrownBy(() -> reader.read(XlsxFixture.zip(entity, "<sst/>"))).isInstanceOf(AdminDataInvalidException.class);
        String far = "<worksheet><sheetData><row r=\"9999999\"><c r=\"A9999999\"><v>1</v></c></row></sheetData></worksheet>";
        assertThatThrownBy(() -> reader.read(XlsxFixture.zip(far, "<sst/>")))
                .isInstanceOf(AdminDataInvalidException.class).hasMessageContaining("너무 큽니다");
    }

    @Test
    void 주택목록이_아닌_큰_시트는_오래_걸리지_않고_거절한다() {
        XlsxFixture sheet = XlsxFixture.sheet();
        Object[] codes = IntStream.range(0, 20).mapToObj(index -> "코드" + index).toArray();
        IntStream.range(0, 2_000).forEach(ignored -> sheet.row(codes));

        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> assertInvalid(sheet, "주택목록을 찾지 못했습니다"));
    }

    @Test
    void 자릿수가_지나친_숫자_칸은_계산하지_않고_거절한다() {
        byte[] longNumber = XlsxFixture.zip("""
                <worksheet><sheetData><row r="1"><c r="A1"><v>%s</v></c></row></sheetData></worksheet>"""
                .formatted("9".repeat(400_000)), "<sst/>");
        byte[] hugeExponent = XlsxFixture.zip("""
                <worksheet><sheetData><row r="1"><c r="A1"><v>1E2147483647</v></c></row></sheetData></worksheet>""", "<sst/>");

        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
            assertThatThrownBy(() -> reader.read(longNumber)).isInstanceOf(AdminDataInvalidException.class);
            assertThatThrownBy(() -> reader.read(hugeExponent)).isInstanceOf(AdminDataInvalidException.class);
        });
    }

    @Test
    void 저장할_수_없는_값은_읽을_때_몇_행인지_알려_준다() {
        String address = "서울특별시 중구 세종대로 110";
        assertInvalid(XlsxFixture.sheet().row("주소", "호", "층수").row(address, 201, "가".repeat(51)), "2행: 층");
        assertInvalid(XlsxFixture.sheet().row("주소", "호", "전용면적").row(address, 201, 12345678), "2행: 전용면적");
        assertInvalid(XlsxFixture.sheet().row("주택군", "주소", "호").row("가".repeat(256), address, 201), "2행: 주택군");
    }

    @Test
    void 호와_동에_단위까지_적힌_목록은_단위를_떼어_같은_집을_한_번만_받는다() {
        String address = "서울특별시 중구 세종대로 110";
        assertThat(reader.read(XlsxFixture.sheet().row("주소", "동", "호").row(address, "101동", "201호").bytes()).homes())
                .extracting(HomeList.Home::buildingDong, HomeList.Home::unitNumber).containsExactly(tuple("101", "201"));
        assertInvalid(XlsxFixture.sheet().row("주소", "호").row(address, "201호").row(address, 201), "같은 집이 두 번");
    }

    private void assertInvalid(XlsxFixture sheet, String message) {
        assertThatThrownBy(() -> reader.read(sheet.bytes())).isInstanceOf(AdminDataInvalidException.class)
                .hasMessageContaining(message);
    }
}
