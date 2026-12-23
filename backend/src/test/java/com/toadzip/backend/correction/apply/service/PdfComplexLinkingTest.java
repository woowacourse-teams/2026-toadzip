package com.toadzip.backend.correction.apply.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.toadzip.backend.announcement.complex.domain.AgencyComplex;
import com.toadzip.backend.announcement.complex.domain.ComplexLinkMethod;
import com.toadzip.backend.announcement.complex.repository.AgencyComplexRepository;
import com.toadzip.backend.correction.apply.domain.PdfComplexes;
import com.toadzip.backend.correction.apply.dto.SupplyCorrection.ComplexCandidate;
import com.toadzip.backend.correction.apply.dto.SupplyCorrection.ComplexOutcome;
import com.toadzip.backend.correction.apply.dto.SupplyCorrection.ComplexResolution;
import com.toadzip.backend.housing.domain.Address;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import com.toadzip.backend.region.repository.RegionCodeResolver;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** 단지 찾기 규칙. 같은 주소 조회(SameAddressComplexes)는 가짜로 두고, 그 결과를 규칙이 어떻게 모아 정하는지 본다. */
class PdfComplexLinkingTest {
    private static final long ANNOUNCEMENT = 7L;
    private static final RentalType TYPE = RentalType.HAPPY_HOUSING;
    private static final String PDF_ADDRESS = "서울특별시 중구 검증로 7";

    private final AgencyComplexRepository agencyRepository = mock(AgencyComplexRepository.class);
    private static final LotParcels NO_PARCELS = new LotParcels(Map.of(), false);

    private final SameAddressComplexes sameAddress = mock(SameAddressComplexes.class);
    private final LotParcelLookup lotParcels = mock(LotParcelLookup.class);
    private final HousingComplexRepository complexes = mock(HousingComplexRepository.class);
    private final RegionCodeResolver regions = mock(RegionCodeResolver.class);
    private final PdfComplexLinking linking = new PdfComplexLinking(agencyRepository, sameAddress,
            new SameNameComplexes(complexes), lotParcels, regions);
    private long nextId = 1;

    {
        // 따로 정하지 않은 주소는 한 곳으로 정해 찾아봤지만 단지가 없는 주소다.
        when(sameAddress.find(any(), any(), any())).thenReturn(new SameAddressComplexes.Found(List.of(), true));
        when(regions.withProvince(any())).thenAnswer(call -> call.getArgument(0));
    }

    private HousingComplex complex(String name, String roadAddress) {
        var address = Address.create(roadAddress, "1111010100100010000", "1111010100", "11", "11110",
                new BigDecimal("37.5"), new BigDecimal("126.9"));
        var complex = HousingComplex.create(name, UUID.randomUUID().toString(), RentalType.HAPPY_HOUSING, address, 10, AgencyCode.LH,
                LocalDate.now(), "INDIVIDUAL", "APARTMENT", "STAIR", true, 10, null, 0);
        ReflectionTestUtils.setField(complex, "id", nextId++);
        return complex;
    }

    private AgencyComplex agency(String name, String roadAddress, HousingComplex linked) {
        var agency = AgencyComplex.observe(null, name, roadAddress, null);
        ReflectionTestUtils.setField(agency, "id", nextId++);
        if (linked != null) {
            agency.linkBySource(linked, ComplexLinkMethod.AUTO, "refiner", Instant.now());
        }
        return agency;
    }

    private void found(String address, HousingComplex... complexes) {
        when(sameAddress.find(List.of(address), TYPE, NO_PARCELS)).thenReturn(new SameAddressComplexes.Found(List.of(complexes), true));
    }

    private ComplexResolution resolveOne(String sheetName, String overviewName, String address,
            AgencyComplex... agency) {
        when(agencyRepository.findAllByAnnouncementIdOrderByIdAsc(ANNOUNCEMENT)).thenReturn(List.of(agency));
        var overviews = overviewName == null ? List.<PdfComplexes.Overview>of()
                : List.of(new PdfComplexes.Overview(overviewName, address, 120));
        var result = linking.resolve(ANNOUNCEMENT, TYPE, PdfComplexes.read(overviews, List.of(sheetName)), NO_PARCELS);
        assertThat(result.complexes()).hasSize(1);
        return result.complexes().getFirst();
    }

    @Test
    void 필지를_찾아_둘_주소는_공고문_주소와_짝이_될_수_있는_준비_단지의_주소다() {
        var linked = agency("연결된 준비 단지", "서울특별시 중구 태평로1가 757", complex("연결 단지", "서울특별시 중구 다른로 1"));
        var unlinked = agency("연결 없는 준비 단지", "서울특별시 중구 태평로1가 758", null);
        when(agencyRepository.findAllByAnnouncementIdOrderByIdAsc(ANNOUNCEMENT)).thenReturn(List.of(linked, unlinked));

        linking.lookUpParcels(ANNOUNCEMENT, List.of(PDF_ADDRESS));

        // 준비 단지가 여럿이면 연결 단지가 있는 준비 단지만 주소로 짝이 될 수 있다.
        verify(lotParcels).lookUp(List.of(PDF_ADDRESS, "서울특별시 중구 태평로1가 757"));

        when(agencyRepository.findAllByAnnouncementIdOrderByIdAsc(ANNOUNCEMENT)).thenReturn(List.of(unlinked));

        linking.lookUpParcels(ANNOUNCEMENT, List.of());

        // 준비 단지가 하나뿐이면 연결이 없어도 공고문 단지 하나와 짝이 된다.
        verify(lotParcels).lookUp(List.of("서울특별시 중구 태평로1가 758"));
    }

    @Test
    void PDF_주소의_같은_곳_단지가_하나면_그_단지로_정한다() {
        var same = complex("옛 이름", PDF_ADDRESS);
        found(PDF_ADDRESS, same);

        var result = resolveOne("공급표 단지", "공급표 단지", PDF_ADDRESS);

        assertThat(result.outcome()).isEqualTo(ComplexOutcome.LINKED);
        assertThat(result.housingComplexId()).isEqualTo(same.getId());
        assertThat(result.candidates()).extracting("housingComplexId").containsExactly(same.getId());
        assertThat(result.name()).isEqualTo("공급표 단지");
        assertThat(result.address()).isEqualTo(PDF_ADDRESS);
        assertThat(result.totalHouseholdCount()).isEqualTo(120);
        assertThat(result.reason()).isNull();
    }

    @Test
    void 시도를_빼고_적은_공고문_주소는_시도를_채워_찾고_결과에는_적힌_주소를_싣는다() {
        when(regions.withProvince("남원시 노송로 1255-9")).thenReturn("전북특별자치도 남원시 노송로 1255-9");
        when(regions.withProvince("강동구 둔촌동 489")).thenReturn("서울특별시 강동구 둔촌동 489");
        var registered = complex("남원노암", "전북특별자치도 남원시 노송로 1255-9");
        found("전북특별자치도 남원시 노송로 1255-9", registered);
        var agency = agency("남원노암 준비 단지", "전북특별자치도 남원시 노송로 1255-9", null);
        var elsewhere = agency("다른 준비 단지", "전북특별자치도 남원시 다른로 1", null);

        var result = resolveOne("남원노암", "남원노암", "남원시 노송로 1255-9", agency, elsewhere);
        linking.lookUpParcels(ANNOUNCEMENT, List.of("강동구 둔촌동 489"));

        assertThat(result.outcome()).isEqualTo(ComplexOutcome.LINKED);
        assertThat(result.housingComplexId()).isEqualTo(registered.getId());
        assertThat(result.agencyComplex().id()).isEqualTo(agency.getId());
        assertThat(result.address()).isEqualTo("남원시 노송로 1255-9");
        // 필지도 단지를 찾을 때와 같은 주소로 찾아 둔다.
        verify(lotParcels).lookUp(List.of("서울특별시 강동구 둔촌동 489"));
    }

    @Test
    void 주소_근거_없이_하나씩이라_짝지은_준비_단지의_연결은_정하지_않고_후보로만_보이고_이름은_개요_이름을_쓴다() {
        var linked = complex("연결 단지", "서울특별시 중구 다른로 1");
        var noAddress = agency("기관 단지명", null, linked);
        var elsewhere = agency("기관 단지명", "서울특별시 중구 기관로 9", linked);

        var withoutPdfAddress = resolveOne("", "공고문 개요 이름", null, noAddress);
        var pdfAddressFoundNothing = resolveOne("", "공고문 개요 이름", PDF_ADDRESS, elsewhere);

        assertThat(List.of(withoutPdfAddress, pdfAddressFoundNothing)).allSatisfy(result -> {
            assertThat(result.outcome()).isEqualTo(ComplexOutcome.CHOOSE);
            assertThat(result.housingComplexId()).isNull();
            assertThat(result.candidates()).extracting("housingComplexId").containsExactly(linked.getId());
            assertThat(result.reason()).startsWith("주소로 단지를 찾지 못했습니다. 기관 자료에 이어져 있던 단지");
            assertThat(result.name()).isEqualTo("공고문 개요 이름");
        });
        assertThat(withoutPdfAddress.agencyComplex().id()).isEqualTo(noAddress.getId());
    }

    @Test
    void 하나씩인_준비_단지라도_PDF_주소가_그_준비_단지_주소와_같으면_연결을_물려받는다() {
        var linked = complex("연결 단지", "서울특별시 중구 다른로 1");
        var agency = agency("기관 단지명", PDF_ADDRESS, linked);

        var result = resolveOne("단지", "단지", PDF_ADDRESS, agency);

        assertThat(result.outcome()).isEqualTo(ComplexOutcome.LINKED);
        assertThat(result.housingComplexId()).isEqualTo(linked.getId());
    }

    @Test
    void 준비_단지_주소로_찾은_단지가_있으면_PDF_주소가_없어도_정한다() {
        var registered = complex("등록 단지", "서울특별시 중구 기관로 9");
        found("서울특별시 중구 기관로 9", registered);
        var agency = agency("기관 단지명", "서울특별시 중구 기관로 9", null);

        var result = resolveOne("", "공고문 개요 이름", null, agency);

        assertThat(result.outcome()).isEqualTo(ComplexOutcome.LINKED);
        assertThat(result.housingComplexId()).isEqualTo(registered.getId());
    }

    @Test
    void 공급표_단지명도_개요도_없으면_짝지은_준비_단지_이름을_정본_공고_단지_이름으로_쓴다() {
        var agency = agency("기관 단지명", null, complex("연결 단지", "서울특별시 중구 다른로 1"));

        var result = resolveOne("", null, null, agency);

        assertThat(result.name()).isEqualTo("기관 단지명");
        assertThat(resolveOne("", null, null).name()).isNull();
    }

    @Test
    void PDF_주소와_기관_주소가_서로_다른_단지를_가리키면_충돌이고_후보는_양쪽_합이다() {
        var byPdf = complex("공고문 쪽", PDF_ADDRESS);
        var byAgency = complex("기관 쪽", "서울특별시 중구 기관로 9");
        found(PDF_ADDRESS, byPdf);
        found("서울특별시 중구 기관로 9", byAgency);
        var agency = agency("기관 단지명", "서울특별시 중구 기관로 9", null);

        var result = resolveOne("단지", "단지", PDF_ADDRESS, agency);

        assertThat(result.outcome()).isEqualTo(ComplexOutcome.CONFLICT);
        assertThat(result.housingComplexId()).isNull();
        assertThat(result.candidates()).extracting("housingComplexId").containsExactly(byPdf.getId(), byAgency.getId());
        assertThat(result.reason()).startsWith("공고문 주소와 기관 주소가 서로 다른 단지를 가리킵니다");
    }

    @Test
    void 두_주소가_함께_가리키는_단지가_있으면_교집합으로_정한다() {
        var common = complex("같은 곳", PDF_ADDRESS);
        var other = complex("PDF만", PDF_ADDRESS);
        found(PDF_ADDRESS, common, other);
        found("서울특별시 중구 기관로 9", common);
        var agency = agency("기관 단지명", "서울특별시 중구 기관로 9", null);

        var result = resolveOne("단지", "단지", PDF_ADDRESS, agency);

        assertThat(result.outcome()).isEqualTo(ComplexOutcome.LINKED);
        assertThat(result.housingComplexId()).isEqualTo(common.getId());
    }

    @Test
    void 같은_주소의_단지가_여럿이면_이름이_같은_하나만_정하고_아니면_고르게_한다() {
        var first = complex("행복 1단지", PDF_ADDRESS);
        var second = complex("행복 2단지", PDF_ADDRESS);
        found(PDF_ADDRESS, first, second);

        var named = resolveOne("행복 2단지", "행복 2단지", PDF_ADDRESS);
        var unnamed = resolveOne("행복", "행복", PDF_ADDRESS);

        assertThat(named.outcome()).isEqualTo(ComplexOutcome.LINKED);
        assertThat(named.housingComplexId()).isEqualTo(second.getId());
        assertThat(named.candidates()).hasSize(1);
        assertThat(unnamed.outcome()).isEqualTo(ComplexOutcome.CHOOSE);
        assertThat(unnamed.housingComplexId()).isNull();
        assertThat(unnamed.candidates()).extracting("housingComplexId").containsExactly(first.getId(), second.getId());
        assertThat(unnamed.reason()).startsWith("같은 주소의 단지가 여러 곳입니다");
    }

    @Test
    void 주소로_찾지_못하면_다른_PDF_단지와_짝짓지_않은_준비_단지의_연결_단지를_후보로_보인다() {
        var linked = complex("기관 연결 단지", "서울특별시 중구 기관로 9");
        var unpaired = agency("다른 기관 단지", "서울특별시 중구 기관로 9", linked);
        var paired = agency("짝 준비 단지", PDF_ADDRESS, null);

        var result = resolveOne("단지", "단지", PDF_ADDRESS, paired, unpaired);

        assertThat(result.outcome()).isEqualTo(ComplexOutcome.CHOOSE);
        assertThat(result.candidates()).extracting("housingComplexId").containsExactly(linked.getId());
        assertThat(result.reason()).startsWith("주소로 단지를 찾지 못했습니다");
    }

    @Test
    void 아무_단지도_찾지_못하면_새_단지가_필요하다() {
        var result = resolveOne("단지", "단지", PDF_ADDRESS);

        assertThat(result.outcome()).isEqualTo(ComplexOutcome.NEW);
        assertThat(result.candidates()).isEmpty();
        assertThat(result.reason()).startsWith("등록된 단지가 없습니다");
    }

    @Test
    void 찾을_주소가_하나도_없으면_새_단지라고_하지_않고_이름으로_찾게_한다() {
        var noAddress = agency("주소 없는 준비 단지", null, null);

        var alone = resolveOne("단지", null, null);
        var withAgency = resolveOne("주소 없는 준비 단지", null, null, noAddress);

        assertThat(List.of(alone, withAgency)).allSatisfy(result -> {
            assertThat(result.outcome()).isEqualTo(ComplexOutcome.CHOOSE);
            assertThat(result.candidates()).isEmpty();
            assertThat(result.reason()).startsWith("공고문과 기관 자료에 단지 주소가 없어");
        });
    }

    @Test
    void 주소를_몰라_찾아보지_못한_단지는_이름이_같은_단지를_후보로만_보이고_정하지_않는다() {
        var same = complex("고척리본타운(고척동 156)", "서울특별시 구로구 고척로52나길 25");
        var other = complex("고척파크푸르지오", "서울특별시 구로구 고척로 1");
        when(complexes.findAllBySupplyTypeAndAdminDeletedFalseOrderByIdAsc(TYPE)).thenReturn(List.of(same, other));

        var result = resolveOne("고척 리본타운", null, null);

        assertThat(result.outcome()).isEqualTo(ComplexOutcome.CHOOSE);
        assertThat(result.housingComplexId()).isNull();
        assertThat(result.candidates()).singleElement().satisfies(candidate -> {
            assertThat(candidate.housingComplexId()).isEqualTo(same.getId());
            assertThat(candidate.sameName()).isTrue();
        });
    }

    @Test
    void 주소로_찾아봤는데_없는_단지는_이름이_같아도_후보로_보이지_않는다() {
        var same = complex("공급표 단지", "서울특별시 중구 다른로 1");
        when(complexes.findAllBySupplyTypeAndAdminDeletedFalseOrderByIdAsc(TYPE)).thenReturn(List.of(same));

        var result = resolveOne("공급표 단지", "공급표 단지", PDF_ADDRESS);

        assertThat(result.outcome()).isEqualTo(ComplexOutcome.NEW);
        assertThat(result.candidates()).isEmpty();
    }

    @Test
    void 주소가_있어도_한_곳으로_정해_찾아보지_못했으면_새_단지라고_하지_않고_이름으로_찾게_한다() {
        String lot = "서울특별시 중구 태평로1가";
        when(sameAddress.find(List.of(lot), TYPE, NO_PARCELS)).thenReturn(SameAddressComplexes.Found.NONE);
        var unsearchedAgency = agency("기관 단지", "서울특별시 중구 태평로2가", null);
        when(sameAddress.find(List.of("서울특별시 중구 태평로2가"), TYPE, NO_PARCELS)).thenReturn(SameAddressComplexes.Found.NONE);
        found("서울특별시 중구 기관로 9");
        var searchedAgency = agency("기관 단지", "서울특별시 중구 기관로 9", null);
        found(PDF_ADDRESS);

        var alone = resolveOne("단지", "단지", lot);
        var withUnsearchedAgency = resolveOne("단지", "단지", lot, unsearchedAgency);
        var withSearchedAgency = resolveOne("단지", "단지", lot, searchedAgency);
        var onlyAgencySearched = resolveOne("단지", null, null, searchedAgency);
        var onlyPdfSearched = resolveOne("단지", "단지", PDF_ADDRESS, unsearchedAgency);

        assertThat(List.of(alone, withUnsearchedAgency)).allSatisfy(result -> {
            assertThat(result.outcome()).isEqualTo(ComplexOutcome.CHOOSE);
            assertThat(result.candidates()).isEmpty();
            assertThat(result.reason()).startsWith("단지 주소로 찾아보지 못했습니다");
        });
        // PDF 주소든 짝지은 준비 단지 주소든 한쪽이라도 한 곳을 정해 찾아봤으면 새 단지가 필요하다.
        assertThat(List.of(withSearchedAgency, onlyAgencySearched, onlyPdfSearched))
                .allSatisfy(result -> assertThat(result.outcome()).isEqualTo(ComplexOutcome.NEW));
    }

    @Test
    void GH_공고문_주소가_도로명_숫자를_빠뜨려도_느슨한_키로_준비_단지를_짝지어_준비_단지_주소로_정한다() {
        var registered = complex("광주역 단지", "광주광역시 북구 광주역8로 14");
        found("광주광역시 북구 광주역8로 14", registered);
        var other = agency("다른 단지", "광주광역시 북구 다른로 3", null);
        var agency = agency("GH 단지", "광주광역시 북구 광주역8로 14", null);

        var result = resolveOne("광주역 단지", "광주역 단지", "광주광역시 북구 광주역로 14", other, agency);

        assertThat(result.agencyComplex().id()).isEqualTo(agency.getId());
        assertThat(result.outcome()).isEqualTo(ComplexOutcome.LINKED);
        assertThat(result.housingComplexId()).isEqualTo(registered.getId());
    }

    @Test
    void GH_준비_단지가_지번_주소여도_연결_단지의_도로명_느슨한_키로_짝지어_연결_단지로_정한다() {
        var linked = complex("광주역 단지", "광주광역시 북구 광주역8로 14");
        var other = agency("다른 단지", "광주광역시 북구 다른로 3", null);
        var agency = agency("GH 단지", "광주광역시 북구 중흥동 123", linked);

        var result = resolveOne("광주역 단지", "광주역 단지", "광주광역시 북구 광주역로 14", other, agency);

        assertThat(result.agencyComplex().id()).isEqualTo(agency.getId());
        assertThat(result.outcome()).isEqualTo(ComplexOutcome.LINKED);
        assertThat(result.housingComplexId()).isEqualTo(linked.getId());
    }

    @Test
    void 하나씩인_준비_단지가_지번_주소여도_연결_단지의_도로명_느슨한_키가_PDF_주소와_같으면_연결을_물려받는다() {
        var linked = complex("광주역 단지", "광주광역시 북구 광주역8로 14");
        var agency = agency("GH 단지", "광주광역시 북구 중흥동 123", linked);

        var result = resolveOne("광주역 단지", "광주역 단지", "광주광역시 북구 광주역로 14", agency);

        assertThat(result.outcome()).isEqualTo(ComplexOutcome.LINKED);
        assertThat(result.housingComplexId()).isEqualTo(linked.getId());
    }

    @Test
    void 도로명과_건물번호가_같아도_시가_다른_준비_단지나_연결_단지와는_짝짓지_않는다() {
        var ansan = complex("안산 단지", "경기도 안산시 단원구 중앙로 100");
        found("경기도 안산시 단원구 중앙로 100", ansan);
        var other = agency("동탄 단지", "경기도 화성시 동탄대로 5", null);

        var byAgency = resolveOne("수원 단지", "수원 단지", "경기도 수원시 중앙로 100", other,
                agency("안산 단지", "경기도 안산시 단원구 중앙로 100", null));
        var byLinked = resolveOne("수원 단지", "수원 단지", "경기도 수원시 중앙로 100", other,
                agency("안산 단지", "경기도 안산시 단원구 고잔동 1", ansan));

        assertThat(byAgency.outcome()).isEqualTo(ComplexOutcome.NEW);
        assertThat(byAgency.agencyComplex()).isNull();
        // 짝짓지 못한 준비 단지의 연결 단지는 사람이 고르는 후보로만 보인다.
        assertThat(byLinked.outcome()).isEqualTo(ComplexOutcome.CHOOSE);
        assertThat(byLinked.housingComplexId()).isNull();
        assertThat(byLinked.agencyComplex()).isNull();
    }

    @Test
    void 주소로_짝지은_준비_단지에_다른_시의_단지가_이어져_있으면_연결하지_않고_고르게_한다() {
        var ansan = complex("안산 단지", "경기도 안산시 단원구 중앙로 100");

        for (var address : List.of("경기도 수원시 팔달구 중앙로 100", "수원시 팔달구 중앙로 100")) {
            var result = resolveOne("수원 단지", "수원 단지", address,
                    agency("수원 단지", "경기도 수원시 팔달구 중앙로 100", ansan));

            assertThat(result.agencyComplex()).isNotNull();
            assertThat(result.outcome()).isEqualTo(ComplexOutcome.CHOOSE);
            assertThat(result.housingComplexId()).isNull();
            assertThat(result.candidates()).extracting(ComplexCandidate::housingComplexId).containsExactly(ansan.getId());
        }
    }

    @Test
    void 공고문이_시도를_빼고_적어도_시가_다른_준비_단지_쪽_단지에는_연결하지_않는다() {
        var ansanAddress = "경기도 안산시 단원구 중앙로 100";
        var ansan = complex("안산 단지", ansanAddress);
        when(regions.withProvince("수원시 중앙로 100")).thenReturn("경기도 수원시 중앙로 100");
        found(ansanAddress, ansan);

        var result = resolveOne("수원 단지", "수원 단지", "수원시 중앙로 100", agency("안산 단지", ansanAddress, ansan));

        assertThat(result.outcome()).isEqualTo(ComplexOutcome.CHOOSE);
        assertThat(result.housingComplexId()).isNull();
    }

    @Test
    void 원천에_없는_준비_단지는_짝으로도_후보_힌트로도_쓰지_않는다() {
        var gone = agency("사라진 단지", PDF_ADDRESS, complex("연결 단지", PDF_ADDRESS));
        gone.markAbsentFromSource();

        var result = resolveOne("단지", "단지", PDF_ADDRESS, gone);

        assertThat(result.outcome()).isEqualTo(ComplexOutcome.NEW);
        assertThat(result.agencyComplex()).isNull();
    }
}
