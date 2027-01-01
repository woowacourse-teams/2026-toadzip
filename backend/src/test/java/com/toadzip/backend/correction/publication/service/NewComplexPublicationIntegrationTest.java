package com.toadzip.backend.correction.publication.service;

import static com.toadzip.backend.correction.publication.service.PdfPublicationFixture.TODAY;
import static com.toadzip.backend.correction.publication.service.PdfPublicationFixture.file;
import static com.toadzip.backend.correction.publication.service.PdfPublicationFixture.pdf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.toadzip.backend.announcement.attachment.repository.external.AnnouncementAttachmentClient;
import com.toadzip.backend.announcement.complex.domain.AgencyComplex;
import com.toadzip.backend.announcement.complex.repository.AgencyComplexRepository;
import com.toadzip.backend.announcement.domain.AnnouncementFixture;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.correction.publication.service.PdfPublicationFixture.Candidate;
import com.toadzip.backend.global.config.MigratedSchemaIntegrationTest;
import com.toadzip.backend.housing.domain.Address;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import com.toadzip.backend.location.domain.GeocodedAddress;
import com.toadzip.backend.location.domain.JusoAddress;
import com.toadzip.backend.location.domain.UtmKCoordinate;
import com.toadzip.backend.location.domain.Wgs84Coordinate;
import com.toadzip.backend.location.exception.AddressLookupException;
import com.toadzip.backend.location.repository.external.JusoAddressClient;
import com.toadzip.backend.location.repository.external.NaverGeocodingClient;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * 자동 공개가 공고문에만 있는 단지를 등록해 공고와 함께 공개한다. 단지 등록과 공고·신청자격 공개가 한 트랜잭션이고 단지 중복은 DB
 * 유니크 인덱스도 막으므로 실제 Flyway 스키마에서 확인한다.
 */
@MigratedSchemaIntegrationTest
// 자동 공개는 기동할 때 공개 방식을 읽는다. 이 값을 켠 컨텍스트를 다른 테스트와 나눠 쓰지 않게 끝나면 닫는다.
@TestPropertySource(properties = {"announcement.auto-run.enabled=true", "announcement.pdf-publication.mode=APPLY"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class NewComplexPublicationIntegrationTest {
    private static final String DONG_CODE = "1114010300";

    @Autowired private PdfPublicationScheduler publication;
    @Autowired private PdfPublicationFixture fixture;
    @Autowired private AnnouncementRepository announcements;
    @Autowired private HousingComplexRepository complexes;
    @Autowired private AgencyComplexRepository agencyComplexes;
    @Autowired private JdbcClient jdbc;
    @Autowired private ObjectMapper json;
    @Autowired private AnnouncementAttachmentClient client;
    @Autowired private JusoAddressClient juso;
    @Autowired private NaverGeocodingClient geocoding;

    /** 테스트마다 다른 도로명과 번지. 앞 테스트가 만든 단지와 같은 곳이 되지 않게 한다. */
    private String road;
    private int lotNumber;
    private String name;

    @BeforeEach
    void setUp() throws IOException {
        jdbc.sql("TRUNCATE ai_jobs, announcements CASCADE").update();
        jdbc.sql("DELETE FROM housing_types").update();
        jdbc.sql("DELETE FROM housing_complexes").update();
        byte[] pdf = pdf(1);
        doAnswer(invocation -> file(pdf)).when(client).read(anyString());
        String digits = UUID.randomUUID().toString().replaceAll("[^0-9]", "") + "12345678";
        road = "새집" + digits.substring(0, 8) + "로";
        lotNumber = Integer.parseInt(digits.substring(0, 3)) + 1;
        name = "새마을" + digits.substring(0, 6);
        doReturn(List.of()).when(juso).search(anyString(), anyInt());
        doReturn(Optional.of(new UtmKCoordinate(new BigDecimal("953900"), new BigDecimal("1952000"))))
                .when(juso).coordinate(any());
    }

    @Test
    void 등록되지_않은_단지를_공고문_주소로_등록하고_주택형을_만들어_공고와_신청자격까지_함께_공개한다() {
        Candidate candidate = fixture.candidate();
        String address = "서울특별시 중구 " + road + " 7";
        JusoAddress building = building(address + " (태평로1가)", lotNumber);
        List<Boolean> transactionActive = new ArrayList<>();
        doAnswer(invocation -> {
            transactionActive.add(TransactionSynchronizationManager.isActualTransactionActive());
            return List.of(building);
        }).when(juso).search(address, 5);
        long job = fixture.succeededJob(candidate, extraction(candidate, Map.of(name + " (중구 태평로동)", address)));

        publication.process();

        assertThat(decisionOf(job)).containsEntry("outcome", "PUBLISHED").containsEntry("eligibility_status", "PUBLISHED")
                .containsEntry("reason", "공고와 신청자격 공개 완료 · 새 단지 등록: " + name);
        assertThat(isPublished(candidate)).isTrue();
        HousingComplex registered = registeredComplexes().getFirst();
        assertThat(registeredComplexes()).hasSize(1);
        assertThat(registered.getName()).isEqualTo(name);
        assertThat(registered.getSupplyType()).isEqualTo(RentalType.HAPPY_HOUSING);
        assertThat(registered.getProvider()).isEqualTo(AgencyCode.LH);
        assertThat(registered.getTotalHouseholdCount()).isEqualTo(150);
        assertThat(registered.getParkingSpaceCount()).isEqualTo(120);
        assertThat(registered.getAddress().getRoadAddress()).isEqualTo(building.roadAddress());
        assertThat(registered.getAddress().getPnu()).isEqualTo(building.pnu());
        assertThat(registered.getAddress().getLegalDongCode()).isEqualTo(DONG_CODE);
        assertThat(registered.getAddress().getCityCountyDistrictCode()).isEqualTo("11140");
        assertThat(registered.getAddress().getLatitude()).isBetween(new BigDecimal("37.5"), new BigDecimal("37.6"));
        assertThat(housingTypes(registered)).containsExactly("36A:36.0000");
        assertThat(linkedComplexIds(candidate)).containsExactly(registered.getId());
        assertThat(jdbc.sql("""
                SELECT actor FROM admin_data_changes
                WHERE resource_type = 'COMPLEX' AND resource_id = ? AND action = 'REGISTER_FROM_ANNOUNCEMENT'
                """).param(registered.getId()).query(String.class).list()).containsExactly("pdf-publication-agent");
        // 외부 주소 검색을 기다리는 동안 DB 트랜잭션과 공고 행 잠금을 쥐지 않는다.
        assertThat(transactionActive).containsExactly(false);
    }

    @Test
    void 공고문이_시도를_빼고_적은_주소도_시도를_채워_위치를_찾고_등록한다() {
        Candidate candidate = fixture.candidate();
        String address = "서울특별시 종로구 " + road + " 7";
        doReturn(List.of(building(address, lotNumber))).when(juso).search(address, 5);
        long job = fixture.succeededJob(candidate, extraction(candidate, Map.of(name, "종로구 " + road + " 7")));

        publication.process();

        assertThat(decisionOf(job)).containsEntry("outcome", "PUBLISHED")
                .containsEntry("reason", "공고와 신청자격 공개 완료 · 새 단지 등록: " + name);
        assertThat(registeredComplexes()).singleElement()
                .satisfies(complex -> assertThat(complex.getAddress().getRoadAddress()).isEqualTo(address));
    }

    @Test
    void 등록한_단지는_같은_주소의_다음_공고가_새로_만들지_않고_이어_쓴다() {
        String address = "서울특별시 중구 " + road + " 7";
        doReturn(List.of(building(address, lotNumber))).when(juso).search(address, 5);
        Candidate first = fixture.candidate();
        fixture.succeededJob(first, extraction(first, Map.of(name, address)));
        publication.process();
        Candidate next = fixture.candidate();
        long job = fixture.succeededJob(next, extraction(next, Map.of("표기가 다른 이름", address)));

        publication.process();

        assertThat(decisionOf(job)).containsEntry("outcome", "PUBLISHED").containsEntry("reason", "공고와 신청자격 공개 완료");
        assertThat(registeredComplexes()).hasSize(1);
        assertThat(linkedComplexIds(next)).isEqualTo(linkedComplexIds(first));
    }

    @Test
    void 건물이_없어_주소_검색에_없는_지번도_지도_좌표와_법정동코드로_등록하고_다음_공고가_이어_쓴다() {
        String lot = unbuiltLot();
        Candidate first = fixture.candidate();
        long firstJob = fixture.succeededJob(first, extraction(first, Map.of(name, lot + " 일원")));
        publication.process();
        Candidate next = fixture.candidate();
        long nextJob = fixture.succeededJob(next, extraction(next, Map.of("표기가 다른 이름", lot)));

        publication.process();

        assertThat(decisionOf(firstJob)).containsEntry("reason", "공고와 신청자격 공개 완료 · 새 단지 등록: " + name);
        assertThat(registeredComplexes()).singleElement().satisfies(complex -> {
            assertThat(complex.getAddress().getRoadAddress()).isEqualTo(lot);
            assertThat(complex.getAddress().getPnu()).isEqualTo("12740253281%04d0001".formatted(lotNumber));
            assertThat(complex.getAddress().getLatitude()).isEqualByComparingTo("34.530123");
        });
        assertThat(decisionOf(nextJob)).containsEntry("outcome", "PUBLISHED");
        assertThat(linkedComplexIds(next)).isEqualTo(linkedComplexIds(first));
    }

    @Test
    void 단지를_등록한_뒤에_보류되면_등록한_단지와_주택형도_남기지_않는다() {
        Candidate candidate = fixture.candidate();
        String address = "서울특별시 중구 " + road + " 7";
        doReturn(List.of(building(address, lotNumber))).when(juso).search(address, 5);
        ObjectNode tree = extraction(candidate, Map.of(name, address));
        // 신청자격 작성은 단지 등록과 공급표 적용이 끝난 뒤에 거절된다.
        tree.withObject("data").remove("eligibility");
        long job = fixture.succeededJob(candidate, tree);

        publication.process();

        assertThat(decisionOf(job)).containsEntry("outcome", "REVIEW")
                .containsEntry("reason", "신청자격을 함께 공개하지 못했습니다. 신청자격 조건과 대상 연결을 확인하세요.");
        assertThat(isPublished(candidate)).isFalse();
        assertThat(registeredComplexes()).isEmpty();
        assertThat(jdbc.sql("SELECT count(*) FROM admin_data_changes WHERE action = 'REGISTER_FROM_ANNOUNCEMENT' "
                + "AND after_value::text LIKE '%' || ? || '%'").param(name).query(Long.class).single()).isZero();
    }

    @Test
    void 이미_공개된_공고는_신청자격을_만들지_못해_다시_판정해도_새_단지를_한_번만_등록하고_공급표를_확정한다() {
        Candidate candidate = fixture.publishedCandidate();
        String address = "서울특별시 중구 " + road + " 7";
        doReturn(List.of(building(address, lotNumber))).when(juso).search(address, 5);
        ObjectNode tree = extraction(candidate, Map.of(name, address));
        tree.withObject("data").remove("eligibility");
        long job = fixture.succeededJob(candidate, tree);

        publication.process();

        assertThat(decisionOf(job)).containsEntry("outcome", "CONFIRMED").containsEntry("eligibility_status", "REVIEW");
        assertThat(decisionOf(job).get("reason").toString()).endsWith(" · 새 단지 등록: " + name);
        assertThat(registeredComplexes()).hasSize(1);
        assertThat(linkedComplexIds(candidate)).containsExactly(registeredComplexes().getFirst().getId());
        assertThat(jdbc.sql("SELECT count(*) FROM admin_data_changes WHERE action = 'REGISTER_FROM_ANNOUNCEMENT' "
                + "AND after_value::text LIKE '%' || ? || '%'").param(name).query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void 모의_판정은_등록할_단지를_기록에만_남기고_등록하지_않는다() {
        Candidate candidate = fixture.candidate();
        String address = "서울특별시 중구 " + road + " 7";
        doReturn(List.of(building(address, lotNumber))).when(juso).search(address, 5);
        long job = fixture.succeededJob(candidate, extraction(candidate, Map.of(name, address)));
        jdbc.sql("UPDATE ai_jobs SET input=jsonb_set(input, '{publication,mode}', '\"SHADOW\"') WHERE id=?")
                .param(job).update();

        publication.process();

        assertThat(decisionOf(job)).containsEntry("outcome", "WOULD_PUBLISH")
                .containsEntry("reason", "공개 기준 통과 · 모의 판정 · 새 단지 등록: " + name);
        assertThat(isPublished(candidate)).isFalse();
        assertThat(registeredComplexes()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            다른 유형   | 같은 곳에 다른 단지('있던 단지', 국민임대)가 있어
            다른 필지   | 같은 곳에 다른 단지('있던 단지', 국민임대)가 있어
            휴지통      | 같은 곳에 다른 단지('있던 단지', 행복주택, 휴지통)가 있어
            같은 이름   | 이름이 같은 단지('NAME 아파트', 행복주택)가 있어
            주소 없음   | 주소 검색에 같은 주소가 없어
            비슷한 주소 | 주소 검색에 같은 주소가 없어
            좌표 없음   | 주소의 좌표를 찾지 못해
            매입임대    | 매입임대라
            """)
    void 새_단지인지_한_곳인지_확실하지_않으면_등록하지_않고_이유를_적어_검수로_남긴다(String scenario, String cause) {
        Candidate candidate = scenario.equals("매입임대")
                ? fixture.candidate(AnnouncementFixture.unconfirmed("LH:" + UUID.randomUUID(), "매입임대 입주자 모집",
                        AgencyCode.LH, TODAY, "https://example.com/notice"))
                : fixture.candidate();
        String address = "서울특별시 중구 " + road + " 7";
        JusoAddress building = building(address, lotNumber);
        doReturn(List.of(building)).when(juso).search(address, 5);
        switch (scenario) {
            case "다른 유형" -> save("있던 단지", "서울특별시 중구 다른길 1", building.pnu(), RentalType.NATIONAL_RENTAL);
            case "다른 필지" -> save("있던 단지", address, null, RentalType.NATIONAL_RENTAL);
            case "휴지통" -> {
                HousingComplex trashed = save("있던 단지", address, building.pnu(), RentalType.HAPPY_HOUSING);
                trashed.moveToTrash(Instant.now());
                complexes.saveAndFlush(trashed);
            }
            case "같은 이름" -> save(name + " 아파트", "서울특별시 중구 다른길 2", null, RentalType.HAPPY_HOUSING);
            case "주소 없음" -> doReturn(List.of()).when(juso).search(address, 5);
            case "비슷한 주소" -> doReturn(List.of(building("서울특별시 중구 " + road + " 70", lotNumber)))
                    .when(juso).search(address, 5);
            case "좌표 없음" -> doReturn(Optional.empty()).when(juso).coordinate(any());
            default -> { }
        }
        long before = complexes.count();
        long job = fixture.succeededJob(candidate, extraction(candidate, Map.of(name, address)));

        publication.process();

        assertThat(decisionOf(job)).containsEntry("outcome", "REVIEW").containsEntry("reason", name
                + ": 등록된 단지를 찾지 못했고, " + cause.replace("NAME", name) + " 자동으로 등록하지 않았습니다.");
        assertThat(isPublished(candidate)).isFalse();
        assertThat(complexes.count()).isEqualTo(before);
    }

    @Test
    void PNU_없이_지번으로_저장된_단지가_있으면_다른_유형이라도_같은_곳에_새로_등록하지_않는다() {
        String lot = unbuiltLot();
        save("있던 단지", lot + " 일원", null, RentalType.NATIONAL_RENTAL);
        Candidate candidate = fixture.candidate();
        long job = fixture.succeededJob(candidate, extraction(candidate, Map.of(name, lot)));

        publication.process();

        assertHeld(job, "같은 곳에 다른 단지('있던 단지', 국민임대)가 있어");
    }

    @Test
    void 기관이_같은_곳으로_알려_준_새_단지는_기관_단지명으로_등록한다() {
        Candidate candidate = fixture.candidate();
        String address = "서울특별시 중구 " + road + " 7";
        doReturn(List.of(building(address, lotNumber))).when(juso).search(address, 5);
        agencyComplexes.saveAndFlush(AgencyComplex.observe(candidate.notice(), name + "나래", address, null));
        long job = fixture.succeededJob(candidate, extraction(candidate, Map.of(name, address)));

        publication.process();

        assertThat(decisionOf(job)).containsEntry("reason", "공고와 신청자격 공개 완료 · 새 단지 등록: " + name + "나래");
        assertThat(registeredComplexes()).hasSize(1);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            다른 곳     | 공고문 주소와 기관 주소가 서로 다른 곳이라
            여러 곳     | 주소 검색에 같은 주소가 여러 곳이라
            검색 못 함  | 주소 검색을 쓸 수 없어
            """)
    void 공고문_주소를_찾았어도_기관_주소가_같은_곳인지_확인하지_못하면_등록하지_않는다(String agencyAnswer, String cause) {
        Candidate candidate = fixture.candidate();
        String address = "서울특별시 중구 " + road + " 7";
        String agencyAddress = "서울특별시 " + road + " 9";
        doReturn(List.of(building(address, lotNumber))).when(juso).search(address, 5);
        JusoAddress other = building("서울특별시 중구 " + road + " 9", lotNumber + 1);
        switch (agencyAnswer) {
            case "다른 곳" -> doReturn(List.of(other)).when(juso).search(agencyAddress, 5);
            case "여러 곳" -> doReturn(List.of(other, building("서울특별시 종로구 " + road + " 9", lotNumber + 2)))
                    .when(juso).search(agencyAddress, 5);
            default -> doThrow(new AddressLookupException("주소 검색을 사용할 수 없습니다.", true))
                    .when(juso).search(agencyAddress, 5);
        }
        agencyComplexes.saveAndFlush(AgencyComplex.observe(candidate.notice(), name, agencyAddress, null));
        long job = fixture.succeededJob(candidate, extraction(candidate, Map.of(name, address)));
        // 재시도 기간이 지나 더 미룰 수 없는 작업이다.
        jdbc.sql("UPDATE ai_jobs SET completed_at = now() - interval '2 hours' WHERE id = ?").param(job).update();

        publication.process();

        assertHeld(job, cause);
    }

    @Test
    void 공고문_지번이_실제로_있는_땅인데_위치를_정하지_못하면_다른_기관_주소로_대신_등록하지_않는다() {
        String lot = unbuiltLot();
        // 새 택지라 같은 동에 법정동코드를 읽을 건물이 없다.
        doReturn(List.of()).when(juso).search("전남광주통합특별시 고흥군 도양읍 용정리", 20);
        String agencyAddress = "서울특별시 중구 " + road + " 7";
        doReturn(List.of(building(agencyAddress, lotNumber))).when(juso).search(agencyAddress, 5);
        Candidate candidate = fixture.candidate();
        agencyComplexes.saveAndFlush(AgencyComplex.observe(candidate.notice(), name, agencyAddress, null));
        long job = fixture.succeededJob(candidate, extraction(candidate, Map.of(name, lot)));

        publication.process();

        assertHeld(job, "지번의 위치를 하나로 정하지 못해");
    }

    @Test
    void 다른_시의_같은_동과_번지에_있는_단지를_공고문_지번의_단지로_잇지_않는다() {
        String lot = "경기도 광주시 역동 " + lotNumber;
        JusoAddress otherCity = new JusoAddress("경기도 성남시 " + road + " 7", "경기도 성남시 역동 " + lotNumber, "4113010100",
                "411303000001", false, 7, 0, false, lotNumber, 0);
        doReturn(List.of(otherCity)).when(juso).search(lot, 5);
        save("성남 단지", otherCity.roadAddress(), otherCity.pnu(), RentalType.HAPPY_HOUSING);
        Candidate candidate = fixture.candidate();
        long job = fixture.succeededJob(candidate, extraction(candidate, Map.of(name, lot)));

        publication.process();

        // 성남 단지에 이었다면 단지가 아니라 주택형을 잇지 못해 보류된다.
        assertThat(decisionOf(job)).containsEntry("outcome", "REVIEW");
        assertThat(decisionOf(job).get("reason").toString()).startsWith(name + ": 단지 주소로 찾아보지 못했습니다.");
        assertThat(linkedComplexIds(candidate)).isEmpty();
    }

    @Test
    void 사람이_골라야_하는_단지가_함께_있으면_새_단지도_찾거나_등록하지_않는다() {
        Candidate candidate = fixture.candidate();
        String address = "서울특별시 중구 " + road + " 7";
        long job = fixture.succeededJob(candidate,
                extraction(candidate, Map.of(name, address, name + "나래", "서울특별시 중구 태평로1가")));

        publication.process();

        assertThat(decisionOf(job)).containsEntry("outcome", "REVIEW");
        assertThat(decisionOf(job).get("reason").toString()).contains(name + "나래: 단지 주소로 찾아보지 못했습니다.");
        assertThat(registeredComplexes()).isEmpty();
        verify(juso, never()).search(address, 5);
    }

    @Test
    void 등록되지_않은_단지가_너무_많은_공고는_찾는_규칙이_어긋났을_수_있어_등록하지_않는다() {
        Candidate candidate = fixture.candidate();
        Map<String, String> many = new LinkedHashMap<>();
        for (char last = '가'; many.size() < 11; last++) {
            many.put(name + last, "서울특별시 중구 " + road + " " + (many.size() + 1));
        }
        long job = fixture.succeededJob(candidate, extraction(candidate, many));

        publication.process();

        assertThat(decisionOf(job)).containsEntry("outcome", "REVIEW")
                .containsEntry("reason", "등록된 단지가 없는 단지가 11곳입니다. 단지를 확인하세요.");
        assertThat(registeredComplexes()).isEmpty();
    }

    @Test
    void 새_단지가_여럿인_공고에서_하나라도_등록할_수_없으면_어느_단지도_등록하지_않는다() {
        Candidate candidate = fixture.candidate();
        String address = "서울특별시 중구 " + road + " 7";
        String unknown = "서울특별시 중구 " + road + " 9";
        doReturn(List.of(building(address, lotNumber))).when(juso).search(address, 5);
        long job = fixture.succeededJob(candidate, extraction(candidate, Map.of(name, address, name + "나래", unknown)));

        publication.process();

        assertThat(decisionOf(job)).containsEntry("outcome", "REVIEW").containsEntry("reason", name
                + "나래: 등록된 단지를 찾지 못했고, 주소 검색에 같은 주소가 없어 자동으로 등록하지 않았습니다.");
        assertThat(registeredComplexes()).isEmpty();
    }

    @Test
    void 한_공고의_두_단지가_같은_필지면_같은_단지일_수_있어_등록하지_않는다() {
        Candidate candidate = fixture.candidate();
        String address = "서울특별시 중구 " + road + " 7";
        String neighbor = "서울특별시 중구 " + road + " 9";
        doReturn(List.of(building(address, lotNumber))).when(juso).search(address, 5);
        doReturn(List.of(building(neighbor, lotNumber))).when(juso).search(neighbor, 5);
        long job = fixture.succeededJob(candidate, extraction(candidate, Map.of(name, address, name + "나래", neighbor)));

        publication.process();

        assertThat(decisionOf(job)).containsEntry("outcome", "REVIEW");
        assertThat(decisionOf(job).get("reason").toString()).contains("이 공고의 다른 단지와 같은 곳이라");
        assertThat(registeredComplexes()).isEmpty();
    }

    @Test
    void 주소_검색이_잠깐_안_되면_결정을_남기지_않고_다음_주기에_등록한다() {
        Candidate candidate = fixture.candidate();
        String address = "서울특별시 중구 " + road + " 7";
        doThrow(new AddressLookupException("주소 검색을 사용할 수 없습니다.", true))
                .doReturn(List.of(building(address, lotNumber))).when(juso).search(address, 5);
        long job = fixture.succeededJob(candidate, extraction(candidate, Map.of(name, address)));

        publication.process();

        assertThat(jdbc.sql("SELECT count(*) FROM pdf_publication_decisions").query(Long.class).single()).isZero();
        assertThat(registeredComplexes()).isEmpty();

        publication.process();

        assertThat(decisionOf(job)).containsEntry("outcome", "PUBLISHED");
        assertThat(registeredComplexes()).hasSize(1);
    }

    @Test
    void 지번으로_적힌_단지도_지도_검색이_잠깐_안_되면_결정을_남기지_않고_다음_주기에_등록한다() {
        String lot = unbuiltLot();
        List<GeocodedAddress> found = geocoding.geocode(lot);
        doThrow(new AddressLookupException("좌표 검색을 사용할 수 없습니다.", true)).doReturn(found)
                .when(geocoding).geocode(lot);
        Candidate candidate = fixture.candidate();
        long job = fixture.succeededJob(candidate, extraction(candidate, Map.of(name, lot)));

        publication.process();

        assertThat(jdbc.sql("SELECT count(*) FROM pdf_publication_decisions").query(Long.class).single()).isZero();
        assertThat(registeredComplexes()).isEmpty();

        publication.process();

        assertThat(decisionOf(job)).containsEntry("outcome", "PUBLISHED");
        assertThat(registeredComplexes()).hasSize(1);
    }

    @Test
    void 주소_검색이_안_되면_남은_새_단지의_주소는_부르지_않는다() {
        Candidate candidate = fixture.candidate();
        doThrow(new AddressLookupException("주소 검색을 사용할 수 없습니다.", true)).when(juso).search(anyString(), anyInt());
        clearInvocations(juso);
        fixture.succeededJob(candidate, extraction(candidate, Map.of(name, "서울특별시 중구 " + road + " 7",
                name + "나래", "서울특별시 중구 " + road + " 9")));

        publication.process();

        verify(juso, times(1)).search(anyString(), anyInt());
    }

    @Test
    void 주소_검색이_한_시간_넘게_안_되면_검수로_남긴다() {
        Candidate candidate = fixture.candidate();
        String address = "서울특별시 중구 " + road + " 7";
        doThrow(new AddressLookupException("주소 검색을 사용할 수 없습니다.", true)).when(juso).search(address, 5);
        long job = fixture.succeededJob(candidate, extraction(candidate, Map.of(name, address)));
        jdbc.sql("UPDATE ai_jobs SET completed_at = now() - interval '2 hours' WHERE id = ?").param(job).update();

        publication.process();

        assertThat(decisionOf(job)).containsEntry("outcome", "REVIEW").containsEntry("reason", name
                + ": 등록된 단지를 찾지 못했고, 주소 검색을 쓸 수 없어 자동으로 등록하지 않았습니다.");
    }

    /** 공급표의 단지를 모두 이 이름·주소의 단지로 바꾼다. 단지마다 주택형 36A 하나를 모집한다. */
    private ObjectNode extraction(Candidate candidate, Map<String, String> addressByName) {
        ObjectNode tree = fixture.verifiedExtraction(candidate);
        ObjectNode data = tree.withObject("data");
        ObjectNode sheet = data.withObject("supplySheet");
        var overviews = data.putArray("complexes");
        var rows = sheet.putArray("housingTypes");
        var cells = sheet.putArray("cells");
        var quotas = sheet.putArray("quotas");
        addressByName.forEach((complexName, address) -> {
            overviews.addObject().put("sourceComplexName", complexName).put("address", address)
                    .put("totalHouseholdCount", 150).put("parkingCount", 120);
            String key = "h" + rows.size();
            rows.addObject().put("key", key).put("name", "36A").put("complexName", complexName).put("exclusiveArea", 36);
            Map<String, String> cell = Map.of("housingType", key, "target", "t0");
            cells.add(json.valueToTree(cell));
            quotas.addObject().put("count", 5).put("kind", "WINNER").putArray("members").add(json.valueToTree(cell));
        });
        return tree;
    }

    /** 건물이 없어 주소 검색에는 없고, 지도 좌표 검색이 찾고, 같은 동에 다른 건물이 있는 지번. */
    private String unbuiltLot() {
        String dong = "전남광주통합특별시 고흥군 도양읍 용정리";
        String lot = dong + " " + lotNumber + "-1";
        doReturn(List.of(new JusoAddress("전남광주통합특별시 고흥군 도양읍 비봉로 1", dong + " 12-3", "1274025328",
                "127703000001", false, 1, 0, false, 12, 3))).when(juso).search(dong, 20);
        doReturn(List.of(new GeocodedAddress("", lot,
                new Wgs84Coordinate(new BigDecimal("34.5301234"), new BigDecimal("127.1401234")))))
                .when(geocoding).geocode(lot);
        return lot;
    }

    private void assertHeld(long job, String cause) {
        assertThat(decisionOf(job)).containsEntry("outcome", "REVIEW").containsEntry("reason",
                name + ": 등록된 단지를 찾지 못했고, " + cause + " 자동으로 등록하지 않았습니다.");
        assertThat(registeredComplexes()).isEmpty();
    }

    private static JusoAddress building(String roadAddress, int lotNumber) {
        return new JusoAddress(roadAddress, "서울특별시 중구 태평로1가 " + lotNumber, DONG_CODE, "111403101001", false, 7, 0,
                false, lotNumber, 0);
    }

    private HousingComplex save(String complexName, String roadAddress, String pnu, RentalType type) {
        return complexes.saveAndFlush(HousingComplex.create(complexName, UUID.randomUUID().toString(), type,
                Address.create(roadAddress, pnu, DONG_CODE, "11", "11140", new BigDecimal("37.5"),
                        new BigDecimal("126.9")), 10, AgencyCode.LH, null, null, null, null, null, null, null, null));
    }

    /** 준비물이 만든 단지('검증단지-')를 뺀, 공고문으로 등록한 단지. */
    private List<HousingComplex> registeredComplexes() {
        return complexes.findAll().stream().filter(complex -> complex.getSourceComplexIdentifier()
                .startsWith(HousingComplex.ANNOUNCEMENT_SOURCE_PREFIX)).toList();
    }

    private List<String> housingTypes(HousingComplex complex) {
        return jdbc.sql("SELECT name || ':' || exclusive_area FROM housing_types WHERE housing_complex_id = ?")
                .param(complex.getId()).query(String.class).list();
    }

    private List<Long> linkedComplexIds(Candidate candidate) {
        return jdbc.sql("""
                SELECT DISTINCT c.housing_complex_id FROM supply_rows r
                JOIN announcement_complexes c ON c.id = r.announcement_complex_id
                WHERE r.announcement_id = ? AND c.housing_complex_id IS NOT NULL
                """).param(candidate.notice().getId()).query(Long.class).list();
    }

    private boolean isPublished(Candidate candidate) {
        return announcements.findById(candidate.notice().getId()).orElseThrow().isPublished();
    }

    private Map<String, Object> decisionOf(long job) {
        return jdbc.sql("SELECT outcome, reason, eligibility_status FROM pdf_publication_decisions WHERE job_id=?")
                .param(job).query().singleRow();
    }
}
