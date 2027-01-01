package com.toadzip.backend.announcement.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.fixture.SupplySheetInputs;
import com.toadzip.backend.announcement.supply.domain.SupplyCategory;
import com.toadzip.backend.announcement.supply.domain.SupplyRow;
import com.toadzip.backend.announcement.supply.domain.SupplyRowSeed;
import com.toadzip.backend.global.config.IntegrationTest;
import com.toadzip.backend.housing.domain.BasicRentalCondition;
import com.toadzip.backend.housing.domain.ComplexHousingTypes;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.HousingType;
import com.toadzip.backend.housing.domain.HousingTypeFixtures;
import com.toadzip.backend.notification.NotificationFixtures;
import com.toadzip.backend.writeownership.service.WriteOwnershipService;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/** PDF 보정 저장이 공고문의 주택형 이름·공급면적·세대수를 공급행이 고른 주택형에 반영하는지 확인한다. */
@IntegrationTest
@Transactional
@Sql("/db/migration/V20261016_01__quality_comparison_workflow.sql")
class AnnouncementHousingTypeUpdateIntegrationTest {
    /** 공고 게시일 2026-10-13의 서울 자정 */
    private static final Instant POSTED_AT = Instant.parse("2026-10-12T15:00:00Z");

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private EntityManager entities;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private WriteOwnershipService ownership;

    private Announcement announcement;
    private HousingComplex complex;
    private HousingType type;
    private SupplyRow row;

    @BeforeEach
    void setUp() {
        doAnswer(call ->
                mock(WriteOwnershipService.Execution.class)).when(ownership).acquire();
        var fixtures = new NotificationFixtures(entities, jdbc);
        announcement = fixtures.announcement();
        complex = fixtures.complex("11140", "1114010100");
        type = HousingTypeFixtures.createFromAnnouncement(complex, "source-36", "36", new BigDecimal("36.91"), new BigDecimal("50.1"), null);
        entities.persist(type);
        row = SupplyRowSeed.create(entities, announcement, complex, type, 0, "알림 테스트 단지", "36A",
                null, null, SupplyCategory.NEW_SUPPLY);
        entities.persist(row);
        entities.flush();
    }

    @Test
    void 공급행을_바꾸지_않아도_공고_값으로_주택형을_갱신하고_단지_이력과_버전을_남긴다() throws Exception {
        long version = complex.getVersion();
        var request = request();
        value(request, "row:" + row.getId(), "36A", "50.6512", 120);

        var preview = preview(request);
        assertThat(preview.path("housingTypes")).hasSize(1);
        assertThat(preview.path("housingTypes").get(0).path("before").path("name").asText()).isEqualTo("36");
        assertThat(preview.path("housingTypes").get(0).path("after").path("householdCount").asInt()).isEqualTo(120);
        apply(request, preview).andExpect(status().isOk());
        entities.flush(); entities.clear();

        var stored = entities.find(HousingType.class, type.getId());
        assertThat(stored.getName()).isEqualTo("36A");
        assertThat(stored.getSupplyArea()).isEqualByComparingTo("50.6512");
        assertThat(stored.getTotalHouseholdCount()).isEqualTo(120);
        assertThat(stored.getAnnouncementObservedAt()).isEqualTo(POSTED_AT);
        assertThat(stored.isNameAdminModified() || stored.isHouseholdCountAdminModified()).isFalse();
        assertThat(entities.find(HousingComplex.class, complex.getId()).getVersion()).isGreaterThan(version);
        assertThat(jdbc.queryForList("SELECT after_value FROM admin_data_changes WHERE resource_type='COMPLEX' "
                + "AND resource_id=? AND action='UPDATE_HOUSING_TYPE_FROM_PDF'", String.class, complex.getId()))
                .singleElement().asString().contains("\"householdCount\":120", "\"announcementId\":" + announcement.getId());
        // 변경 전 값은 공고 값을 반영하기 전에 뜬 주택형 값이다.
        assertThat(jdbc.queryForList("SELECT before_value FROM admin_data_changes WHERE resource_type='COMPLEX' "
                + "AND resource_id=? AND action='UPDATE_HOUSING_TYPE_FROM_PDF'", String.class, complex.getId()))
                .singleElement().asString().contains("\"name\":\"36\"").doesNotContain("\"householdCount\":120");
        assertThat(jdbc.queryForObject("SELECT after_value FROM admin_data_changes WHERE resource_type='ANNOUNCEMENT' "
                + "AND resource_id=? AND action='CORRECT_FROM_PDF'", String.class, announcement.getId()))
                .contains("\"housingTypes\"");
    }

    @Test
    void 고른_공급대상의_금액으로_주택형_기본_임대조건을_갱신하고_출처를_공고문으로_남긴다() throws Exception {
        var request = request();
        value(request, "row:" + row.getId(), null, null, null).put("basicDeposit", 8_100_000L).put("basicMonthlyRent", 156_230L);

        var preview = preview(request);
        assertThat(preview.path("housingTypes").get(0).path("after").path("basicDeposit").asLong()).isEqualTo(8_100_000L);
        apply(request, preview).andExpect(status().isOk());
        entities.flush(); entities.clear();

        var stored = entities.find(HousingType.class, type.getId());
        assertThat(stored.getBasicRentalCondition()).isEqualTo(new BasicRentalCondition(8_100_000L, 156_230L, POSTED_AT));
        assertThat(stored.getRentalConditionSource()).isEqualTo("ANNOUNCEMENT");
        assertThat(jdbc.queryForList("SELECT after_value FROM admin_data_changes WHERE resource_type='COMPLEX' "
                + "AND resource_id=? AND action='UPDATE_HOUSING_TYPE_FROM_PDF'", String.class, complex.getId()))
                .singleElement().asString().contains("\"basicDeposit\":8100000", "\"basicMonthlyRent\":156230");
    }

    @Test
    void 기본_보증금이나_월_임대료만_보내면_공고_값을_반영하지_않는다() throws Exception {
        var request = request();
        value(request, "row:" + row.getId(), null, null, null).put("basicDeposit", 8_100_000L);

        mvc.perform(post(root() + "/preview").with(user("admin").roles("ADMIN")).with(csrf())
                .contentType("application/json").content(request.toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("기본 보증금과 월 임대료는 함께")));
    }

    @Test
    void 같은_주택형을_고른_행들의_기본_임대조건이_다르면_지금_값을_유지한다() throws Exception {
        var second = SupplyRowSeed.create(entities, announcement, complex, type, 1, "알림 테스트 단지",
                "36B", null, null, SupplyCategory.NEW_SUPPLY);
        entities.persist(second);
        entities.flush();
        var request = request();
        value(request, "row:" + row.getId(), "36A", null, null).put("basicDeposit", 8_100_000L).put("basicMonthlyRent", 156_230L);
        value(request, "row:" + second.getId(), "36A", null, null).put("basicDeposit", 8_623_000L).put("basicMonthlyRent", 161_140L);

        var preview = preview(request);
        assertThat(preview.path("housingTypeWarnings").toString()).contains("공고 값이 서로 달라 지금 값을 유지합니다: 기본 임대조건");
        apply(request, preview).andExpect(status().isOk());
        entities.flush(); entities.clear();

        assertThat(entities.find(HousingType.class, type.getId()).getBasicRentalCondition()).isNull();
    }

    @Test
    void 관리자가_고친_세대수는_유지하고_고치지_않은_이름은_공고로_갱신한다() throws Exception {
        ComplexHousingTypes.ofIncludingTrash(List.of(type)).revise(type, "36", new BigDecimal("36.91"), 7);
        entities.flush();
        var request = request();
        value(request, "row:" + row.getId(), "36A", null, 120);

        var preview = preview(request);
        assertThat(preview.path("housingTypeWarnings").toString()).contains("관리자가 고친 세대수를 유지합니다");
        assertThat(preview.path("housingTypes").get(0).path("after").path("householdCount").asInt()).isEqualTo(7);
        apply(request, preview).andExpect(status().isOk());
        entities.flush(); entities.clear();

        var stored = entities.find(HousingType.class, type.getId());
        assertThat(stored.getName()).isEqualTo("36A");
        assertThat(stored.getTotalHouseholdCount()).isEqualTo(7);
    }

    @Test
    void 단지_전체와_맞던_세대수_합을_깨는_공고_세대수는_쓰지_않고_나머지는_반영한다() throws Exception {
        // 단지 전체 100세대 = 36형 60 + 46형 40. 공고문은 두 주택형을 합친 100을 36A 건설호수로 적었다.
        ReflectionTestUtils.setField(type, "totalHouseholdCount", 60);
        entities.persist(HousingTypeFixtures.createFromAnnouncement(complex, "source-46", "46",
                new BigDecimal("46.9"), null, 40));
        entities.flush();
        var request = request();
        value(request, "row:" + row.getId(), "36A", "50.6512", 100);

        var preview = preview(request);
        assertThat(preview.path("housingTypeWarnings").toString())
                .contains("36: 공고 값으로 바꾸면 주택형 세대수 합이 단지 전체 100세대와 어긋나 세대수 60을(를) 유지합니다(공고 100).");
        assertThat(preview.path("housingTypes").get(0).path("after").path("householdCount").asInt()).isEqualTo(60);
        apply(request, preview).andExpect(status().isOk());
        entities.flush(); entities.clear();

        var stored = entities.find(HousingType.class, type.getId());
        assertThat(stored.getName()).isEqualTo("36A");
        assertThat(stored.getSupplyArea()).isEqualByComparingTo("50.6512");
        assertThat(stored.getTotalHouseholdCount()).isEqualTo(60);
    }

    @Test
    void 비어_있던_세대수를_채워_합이_넘쳐도_다시_적용할_때_지킨_세대수를_바꾸지_않는다() throws Exception {
        // 단지 전체 100세대 = 36형 100 + 세대수를 모르는 59형. 공고문은 36형 130, 59형 20으로 읽혔다.
        ReflectionTestUtils.setField(type, "totalHouseholdCount", 100);
        var unknown = HousingTypeFixtures.createFromAnnouncement(complex, "source-59", "59",
                new BigDecimal("59.9"), null, null);
        entities.persist(unknown);
        entities.flush();

        for (int time = 1; time <= 2; time++) {
            var request = request();
            if (time == 1) { addType(request, "unknown", "59", 1).put("housingTypeId", unknown.getId()); }
            value(request, keyOf(request, type), "36", null, 130);
            value(request, keyOf(request, unknown), "59", null, 20);

            var preview = preview(request);
            assertThat(preview.path("housingTypeWarnings").toString())
                    .contains("36: 공고 값으로 바꾸면 주택형 세대수 합이 단지 전체 100세대와 어긋나 세대수 100을(를) 유지합니다(공고 130).");
            apply(request, preview).andExpect(status().isOk());
            entities.flush(); entities.clear();

            assertThat(entities.find(HousingType.class, type.getId()).getTotalHouseholdCount()).isEqualTo(100);
            assertThat(entities.find(HousingType.class, unknown.getId()).getTotalHouseholdCount()).isEqualTo(20);
        }
    }

    @Test
    void 숫자_형명을_대신하는_새_주택형의_세대수로_맞던_합이_깨지면_저장하기_전에_알린다() throws Exception {
        // 단지 전체 100세대 = 36형 60 + 46형 40. 36형은 새 주택형 36A로 바뀌는데, 공고문은 두 주택형을 합친 100을 적었다.
        ReflectionTestUtils.setField(type, "totalHouseholdCount", 60);
        entities.persist(HousingTypeFixtures.createFromAnnouncement(complex, "source-46", "46",
                new BigDecimal("46.9"), null, 40));
        entities.flush();
        var request = request();
        firstType(request).putNull("housingTypeId").putObject("newHousingType").put("name", "36A")
                .put("exclusiveArea", new BigDecimal("36.91")).putNull("supplyArea");
        value(request, "row:" + row.getId(), "36A", null, 100);

        var preview = preview(request);

        assertThat(preview.path("supply").path("replacedHousingTypes")).hasSize(1);
        assertThat(preview.path("housingTypeWarnings").toString())
                .contains("주택형 세대수 합 140세대가 단지 전체 100세대와 어긋납니다. 세대수를 확인하세요.");
    }

    @Test
    void 새_주택형으로_나눠도_세대수_합이_단지_전체와_맞으면_공고_세대수를_반영한다() throws Exception {
        // 새 주택형을 먼저 만든 뒤에도 미리보기와 같은 판단으로 쓴다.
        ReflectionTestUtils.setField(type, "totalHouseholdCount", 100);
        entities.flush();
        var request = request();
        value(request, "row:" + row.getId(), "36A", null, 70);
        addType(request, "added", "36B", 1).putObject("newHousingType").put("name", "36B")
                .put("exclusiveArea", new BigDecimal("36.91")).putNull("supplyArea");
        value(request, "added", "36B", null, 30);

        var preview = preview(request);
        assertThat(preview.path("housingTypeWarnings").toString()).doesNotContain("단지 전체");
        apply(request, preview).andExpect(status().isOk());
        entities.flush(); entities.clear();

        assertThat(entities.find(HousingType.class, type.getId()).getTotalHouseholdCount()).isEqualTo(70);
        assertThat(typesNamed("36B")).singleElement().extracting(HousingType::getTotalHouseholdCount).isEqualTo(30);
    }

    @Test
    void 숫자_형명이_나뉘어_휴지통으로_가면_그_세대수를_빼고_합이_맞는지_본다() throws Exception {
        // 단지 전체 100세대 = 36형 50 + 46형 50. 공고문은 36을 36A 30·36B 30으로 나누고 46형을 40으로 적었다.
        ReflectionTestUtils.setField(type, "totalHouseholdCount", 50);
        var other = HousingTypeFixtures.createFromAnnouncement(complex, "source-46", "46",
                new BigDecimal("46.9"), null, 50);
        entities.persist(other);
        entities.flush();
        var request = request();
        firstType(request).putNull("housingTypeId").putObject("newHousingType").put("name", "36A")
                .put("exclusiveArea", new BigDecimal("36.91")).putNull("supplyArea");
        value(request, "row:" + row.getId(), "36A", null, 30);
        addType(request, "split", "36B", 1).putObject("newHousingType").put("name", "36B")
                .put("exclusiveArea", new BigDecimal("36.91")).putNull("supplyArea");
        value(request, "split", "36B", null, 30);
        addType(request, "other", "46", 2).put("housingTypeId", other.getId());
        value(request, "other", "46", null, 40);

        var preview = preview(request);
        assertThat(preview.path("supply").path("replacedHousingTypes")).hasSize(1);
        assertThat(preview.path("housingTypeWarnings").toString()).doesNotContain("단지 전체");
        apply(request, preview).andExpect(status().isOk());
        entities.flush(); entities.clear();

        assertThat(entities.find(HousingType.class, other.getId()).getTotalHouseholdCount()).isEqualTo(40);
        assertThat(jdbc.queryForObject("SELECT sum(total_household_count) FROM housing_types "
                + "WHERE housing_complex_id = ? AND NOT admin_deleted", Integer.class, complex.getId())).isEqualTo(100);
    }

    @Test
    void 공고_값의_이름이_같은_단지의_다른_주택형_이름이면_이름은_바꾸지_않고_나머지는_반영한다() throws Exception {
        // 단지 주택타입은 이름으로 나누므로 이름을 바꿔 같은 이름 주택형이 둘이 되지 않게 한다.
        entities.persist(HousingTypeFixtures.createFromAnnouncement(complex, "source-36b", "36B", new BigDecimal("36.91"), null, null));
        entities.flush();
        var request = request();
        value(request, "row:" + row.getId(), "36b형", null, 120);

        var preview = preview(request);
        assertThat(preview.path("housingTypeWarnings").toString()).contains("같은 단지에 '36b형' 주택형이 있어 이름을 바꾸지 않습니다");
        apply(request, preview).andExpect(status().isOk());
        entities.flush(); entities.clear();

        var stored = entities.find(HousingType.class, type.getId());
        assertThat(stored.getName()).isEqualTo("36");
        assertThat(stored.getTotalHouseholdCount()).isEqualTo(120);
    }

    @Test
    void 한_저장에서_같은_단지_두_주택형을_같은_새_이름으로_바꾸면_둘_다_이름을_바꾸지_않는다() throws Exception {
        var joint = HousingTypeFixtures.createFromAnnouncement(complex, "source-46", "46", new BigDecimal("46.5"), null, null);
        entities.persist(joint); entities.flush();
        var request = request();
        addType(request, "new:46", "46A", 1).put("housingTypeId", joint.getId());
        value(request, "row:" + row.getId(), "59C", null, 120);
        value(request, "new:46", "59C형", null, 30);

        var preview = preview(request);
        assertThat(preview.path("housingTypeWarnings").toString())
                .contains("36: 이번 저장에서 같은 단지의 다른 주택형도 '59C' 이름을 쓰려 해 이름을 바꾸지 않습니다")
                .contains("46: 이번 저장에서 같은 단지의 다른 주택형도 '59C형' 이름을 쓰려 해 이름을 바꾸지 않습니다");
        apply(request, preview).andExpect(status().isOk());
        entities.flush(); entities.clear();

        assertThat(entities.find(HousingType.class, type.getId())).extracting(HousingType::getName, HousingType::getTotalHouseholdCount)
                .containsExactly("36", 120);
        assertThat(entities.find(HousingType.class, joint.getId())).extracting(HousingType::getName, HousingType::getTotalHouseholdCount)
                .containsExactly("46", 30);
    }

    @Test
    void 한_저장에서_새로_만드는_주택형의_이름으로는_다른_주택형_이름을_바꾸지_않는다() throws Exception {
        var request = request();
        addType(request, "new:59", "59A", 1).putObject("newHousingType").put("name", "59").put("exclusiveArea", new BigDecimal("59.9"));
        value(request, "row:" + row.getId(), "59", null, 120);

        var preview = preview(request);
        assertThat(preview.path("housingTypeWarnings").toString())
                .contains("36: 이번 저장에서 같은 단지의 다른 주택형도 '59' 이름을 쓰려 해 이름을 바꾸지 않습니다");
        assertThat(preview.path("housingTypes").get(0).path("after").path("name").asText()).isEqualTo("36");
        apply(request, preview).andExpect(status().isOk());
        entities.flush(); entities.clear();

        assertThat(entities.find(HousingType.class, type.getId())).extracting(HousingType::getName, HousingType::getTotalHouseholdCount)
                .containsExactly("36", 120);
        assertThat(typesNamed("59")).hasSize(1);
    }

    @Test
    void 새로_만드는_주택형의_공고_이름이_같은_단지의_다른_주택형_이름이면_만들_이름을_쓴다() throws Exception {
        var request = request();
        addType(request, "new:59", "59A", 1).putObject("newHousingType").put("name", "59").put("exclusiveArea", new BigDecimal("59.9"));
        value(request, "new:59", "36", null, 44);

        var preview = preview(request);
        assertThat(preview.path("housingTypeWarnings").toString()).contains("59: 같은 단지에 '36' 주택형이 있어 이름을 바꾸지 않습니다");
        assertThat(preview.path("housingTypes").get(0).path("after").path("name").asText()).isEqualTo("59");
        apply(request, preview).andExpect(status().isOk());
        entities.flush(); entities.clear();

        assertThat(typesNamed("59")).extracting(HousingType::getTotalHouseholdCount).containsExactly(44);
        assertThat(typesNamed("36")).hasSize(1);
    }

    @Test
    void 관리자가_이름을_고쳐_공고_이름을_받지_않는_주택형은_다른_주택형의_이름_변경을_막지_않는다() throws Exception {
        var joint = HousingTypeFixtures.createFromAnnouncement(complex, "source-46", "46", new BigDecimal("46.5"), null, null);
        entities.persist(joint);
        ComplexHousingTypes.ofIncludingTrash(List.of(type, joint)).revise(type, "36관리", new BigDecimal("36.91"), null);
        entities.flush();
        var request = request();
        addType(request, "new:46", "46A", 1).put("housingTypeId", joint.getId());
        value(request, "row:" + row.getId(), "59C", null, 120);
        value(request, "new:46", "59C", null, 30);

        var preview = preview(request);
        assertThat(preview.path("housingTypeWarnings").toString()).contains("36관리: 관리자가 고친 주택형 이름을 유지합니다")
                .doesNotContain("이번 저장에서");
        apply(request, preview).andExpect(status().isOk());
        entities.flush(); entities.clear();

        assertThat(entities.find(HousingType.class, type.getId()).getName()).isEqualTo("36관리");
        assertThat(entities.find(HousingType.class, joint.getId()).getName()).isEqualTo("59C");
    }

    @Test
    void 표기만_다른_같은_주택형을_한_저장에서_두_번_새로_만들지_않는다() throws Exception {
        var request = request();
        addType(request, "new:a", "59A", 1).putObject("newHousingType").put("name", "59A").put("exclusiveArea", new BigDecimal("59.93"));
        addType(request, "new:b", "059.9300A", 2).putObject("newHousingType").put("name", "059.9300A")
                .put("exclusiveArea", new BigDecimal("59.93"));

        mvc.perform(post(root() + "/preview").with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType("application/json").content(request.toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("'059.9300A' 새 주택형은 함께 만드는 '59A'와 같은 주택형입니다")));
    }

    @Test
    void 더_최근_공고를_반영한_주택형은_이른_공고로_되돌리지_않는다() throws Exception {
        var later = Instant.parse("2026-10-31T15:00:00Z");
        jdbc.update("UPDATE housing_types SET announcement_observed_at=? WHERE id=?", Timestamp.from(later), type.getId());
        entities.clear();
        var request = request();
        value(request, "row:" + row.getId(), "36A", "50.6512", 120);

        // 더 최근 공고 값을 지키느라 바꿀 주택형이 없으면 '변경 없음'으로 넘어간다(거절하지 않는다).
        assertThat(preview(request).path("unchanged").asBoolean()).isTrue();

        request.withArray("fields").add("name");
        var preview = preview(request);
        assertThat(preview.path("housingTypes")).isEmpty();
        assertThat(preview.path("housingTypeWarnings").toString()).contains("더 최근 공고(2026-11-01)의 주택형 값을 유지합니다");
        apply(request, preview).andExpect(status().isOk());
        entities.flush(); entities.clear();
        var stored = entities.find(HousingType.class, type.getId());
        assertThat(stored.getName()).isEqualTo("36");
        assertThat(stored.getTotalHouseholdCount()).isNull();
        assertThat(stored.getAnnouncementObservedAt()).isEqualTo(later);
    }

    @Test
    void 새로_만드는_주택형에는_공고_세대수를_넣고_보호하지_않는다() throws Exception {
        var request = request();
        var input = firstType(request);
        input.putNull("housingTypeId");
        input.putObject("newHousingType").put("name", "59").put("exclusiveArea", new BigDecimal("59.9"))
                .put("supplyArea", new BigDecimal("80.2"));
        value(request, input.path("key").asText(), "59", "80.2", 44);

        var preview = preview(request);
        assertThat(preview.path("housingTypes").get(0).path("housingTypeId").isNull()).isTrue();
        apply(request, preview).andExpect(status().isOk());
        entities.flush(); entities.clear();

        var created = entities.find(SupplyRow.class, row.getId()).getHousingType();
        assertThat(created.getId()).isNotEqualTo(type.getId());
        assertThat(created.getName()).isEqualTo("59");
        assertThat(created.getTotalHouseholdCount()).isEqualTo(44);
        assertThat(created.isNameAdminModified() || created.isHouseholdCountAdminModified()).isFalse();
    }

    @Test
    void 한_주택형에_서로_다른_공고_값이_오면_그_필드만_지금_값을_유지한다() throws Exception {
        var second = SupplyRowSeed.create(entities, announcement, complex, type, 1, "알림 테스트 단지",
                "36B", null, null, SupplyCategory.NEW_SUPPLY);
        entities.persist(second);
        entities.flush();
        var request = request();
        value(request, "row:" + row.getId(), "36A", null, 120);
        value(request, "row:" + second.getId(), "36A", "50.6512", 121);

        var preview = preview(request);
        assertThat(preview.path("housingTypeWarnings").toString()).contains("공고 값이 서로 달라 지금 값을 유지합니다: 세대수");
        assertThat(preview.path("housingTypes")).hasSize(1);
        apply(request, preview).andExpect(status().isOk());
        entities.flush(); entities.clear();

        var stored = entities.find(HousingType.class, type.getId());
        assertThat(stored.getName()).isEqualTo("36A");
        assertThat(stored.getSupplyArea()).isEqualByComparingTo("50.6512");
        assertThat(stored.getTotalHouseholdCount()).isNull();
    }

    @Test
    void 같은_주택형을_고른_행들이_함께_비운_값은_지금_값을_유지하고_나머지는_반영한다() throws Exception {
        var second = SupplyRowSeed.create(entities, announcement, complex, type, 1, "알림 테스트 단지",
                "36B", null, null, SupplyCategory.NEW_SUPPLY);
        entities.persist(second);
        entities.flush();
        var request = request();
        value(request, "row:" + row.getId(), null, null, 120);
        value(request, "row:" + second.getId(), null, null, 120);

        var preview = preview(request);
        assertThat(preview.path("housingTypeWarnings")).isEmpty();
        apply(request, preview).andExpect(status().isOk());
        entities.flush(); entities.clear();
        var stored = entities.find(HousingType.class, type.getId());
        assertThat(stored.getName()).isEqualTo("36");
        assertThat(stored.getSupplyArea()).isEqualByComparingTo("50.1");
        assertThat(stored.getTotalHouseholdCount()).isEqualTo(120);
    }

    @Test
    void 값이_같은_공고도_다른_변경과_함께_저장하면_반영한_게시_시각을_남긴다() throws Exception {
        var request = request();
        request.withArray("fields").add("name");
        value(request, "row:" + row.getId(), "36", "50.1", null);

        var preview = preview(request);
        assertThat(preview.path("housingTypes")).isEmpty();
        apply(request, preview).andExpect(status().isOk());
        entities.flush(); entities.clear();
        assertThat(entities.find(HousingType.class, type.getId()).getAnnouncementObservedAt()).isEqualTo(POSTED_AT);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM admin_data_changes WHERE action='UPDATE_HOUSING_TYPE_FROM_PDF'",
                Long.class)).isZero();
    }

    @Test
    void 값이_같은_공고_값만_보내도_반영한_게시_시각을_남긴다() throws Exception {
        var request = request();
        value(request, "row:" + row.getId(), "36", "50.1", null);

        var preview = preview(request);
        assertThat(preview.path("housingTypes")).isEmpty();
        apply(request, preview).andExpect(status().isOk());
        entities.flush(); entities.clear();
        assertThat(entities.find(HousingType.class, type.getId()).getAnnouncementObservedAt()).isEqualTo(POSTED_AT);
    }

    @Test
    void 같은_저장에서_고친_게시일로_공고_순서를_판단한다() throws Exception {
        jdbc.update("UPDATE housing_types SET announcement_observed_at=? WHERE id=?",
                Timestamp.from(Instant.parse("2026-10-19T15:00:00Z")), type.getId());
        entities.clear();
        var request = request();
        ((ObjectNode) request.path("document").path("announcement")).put("postedDate", "2026-11-01");
        request.withArray("fields").add("postedDate");
        value(request, "row:" + row.getId(), null, null, 120);

        var preview = preview(request);
        assertThat(preview.path("housingTypes").findValuesAsString("rowKey")).containsExactly("row:" + row.getId());
        apply(request, preview).andExpect(status().isOk());
        entities.flush(); entities.clear();
        var stored = entities.find(HousingType.class, type.getId());
        assertThat(stored.getTotalHouseholdCount()).isEqualTo(120);
        assertThat(stored.getAnnouncementObservedAt()).isEqualTo(Instant.parse("2026-10-31T15:00:00Z"));
    }

    @Test
    void 이미_반영한_같은_날_같은_값만_보내면_바뀐_것이_없다() throws Exception {
        jdbc.update("UPDATE housing_types SET announcement_observed_at=? WHERE id=?", Timestamp.from(POSTED_AT), type.getId());
        entities.clear();
        var request = request();
        value(request, "row:" + row.getId(), "36", "50.1", null);

        var preview = json.readTree(mvc.perform(post(root() + "/preview").with(user("admin").roles("ADMIN")).with(csrf())
                .contentType("application/json").content(request.toString()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).path("data");

        assertThat(preview.path("unchanged").asBoolean()).isTrue();
        assertThat(preview.path("housingTypes")).isEmpty();
        assertThat(jdbc.queryForObject("SELECT announcement_observed_at FROM housing_types WHERE id = ?", Timestamp.class,
                type.getId()).toInstant()).isEqualTo(POSTED_AT);
    }

    @Test
    void 미리보기_뒤_주택형이_바뀌면_저장하지_않는다() throws Exception {
        var request = request();
        value(request, "row:" + row.getId(), "36A", null, 120);
        var preview = preview(request);
        jdbc.update("UPDATE housing_types SET total_household_count=9 WHERE id=?", type.getId());
        entities.clear();

        apply(request, preview).andExpect(status().isConflict());
        entities.clear();
        assertThat(entities.find(HousingType.class, type.getId()).getTotalHouseholdCount()).isEqualTo(9);
    }

    @Test
    void 공급면적_없이_만드는_새_주택형에_세대수만_넣는다() throws Exception {
        var request = request();
        var input = firstType(request);
        input.putNull("housingTypeId");
        input.putObject("newHousingType").put("name", "59").put("exclusiveArea", new BigDecimal("59.9"));
        value(request, input.path("key").asText(), null, null, 44);

        var preview = preview(request);
        assertThat(preview.path("housingTypes").get(0).path("after").path("supplyArea").isNull()).isTrue();
        apply(request, preview).andExpect(status().isOk());
        entities.flush(); entities.clear();
        var created = entities.find(SupplyRow.class, row.getId()).getHousingType();
        assertThat(created.getTotalHouseholdCount()).isEqualTo(44);
        assertThat(created.getSupplyArea()).isNull();
    }

    @Test
    void 휴지통_단지의_주택형에는_공고_값을_반영하지_않는다() throws Exception {
        // 단지를 휴지통에 넣으면 공고 상세의 단지도 바뀌므로 휴지통에 넣은 뒤의 화면에서 요청을 만든다.
        jdbc.update("UPDATE housing_complexes SET admin_deleted=true WHERE id=?", complex.getId());
        entities.clear();
        var request = request();
        value(request, "row:" + row.getId(), "36A", null, 120);

        mvc.perform(post(root() + "/preview").with(user("admin").roles("ADMIN")).with(csrf())
                .contentType("application/json").content(request.toString()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ADMIN_DATA_TRASHED"))
                .andExpect(jsonPath("$.message").value(containsString("휴지통 단지의 주택형")));
    }

    @Test
    void PNU_없는_공급행을_빈_칸으로_보내도_바뀐_공급행으로_보지_않는다() throws Exception {
        var request = request();
        firstType(request).put("supplyPnu", "");
        request.withArray("fields").add("name");

        var preview = preview(request);
        assertThat(preview.path("supply").isNull()).isTrue();
        apply(request, preview).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT supply_pnu FROM supply_rows WHERE id=?", String.class, row.getId())).isNull();
    }

    @Test
    void 공급표에서_뺀_주택형에는_공고_값을_반영하지_않는다() throws Exception {
        var request = request();
        for (var name : List.of("housingTypes", "targets", "cells", "quotas", "leaseTerms")) {
            sheet(request).withArray(name).removeAll();
        }
        value(request, "row:" + row.getId(), "36A", null, 120);

        mvc.perform(post(root() + "/preview").with(user("admin").roles("ADMIN")).with(csrf())
                .contentType("application/json").content(request.toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("주택형이 없거나 중복")));
    }

    @Test
    void 같은_이름_주택형이_있거나_휴지통에_있으면_새로_만들지_않는다() throws Exception {
        var trashed = HousingTypeFixtures.createFromAnnouncement(complex, "source-59", "59", new BigDecimal("59.9"), null, null);
        entities.persist(trashed);
        trashed.moveToTrash();
        entities.flush();
        var request = request();
        var input = firstType(request);
        input.putNull("housingTypeId");
        input.putObject("newHousingType").put("name", "59").put("exclusiveArea", new BigDecimal("59.90"));

        mvc.perform(post(root() + "/preview").with(user("admin").roles("ADMIN")).with(csrf())
                .contentType("application/json").content(request.toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("휴지통에 있습니다")));

        // 이름이 같은 주택형(36)이 단지에 있으면 면적이 달라도 새로 만들지 않는다.
        ((ObjectNode) input.get("newHousingType")).put("name", "36형").put("exclusiveArea", new BigDecimal("36.9500"));
        mvc.perform(post(root() + "/preview").with(user("admin").roles("ADMIN")).with(csrf())
                .contentType("application/json").content(request.toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("이 단지에 있습니다")));
    }

    @Test
    void 공급표의_주택형마다_공고_값을_따로_반영하고_새로_만드는_주택형에도_반영한다() throws Exception {
        var joint = HousingTypeFixtures.createFromAnnouncement(complex, "source-46", "46", new BigDecimal("46.5"), null, null);
        entities.persist(joint); entities.flush();
        var request = request();
        addType(request, "new:46", "46A", 1).put("housingTypeId", joint.getId());
        addType(request, "new:59", "59A", 2).putObject("newHousingType").put("name", "59").put("exclusiveArea", new BigDecimal("59.9"));
        value(request, "row:" + row.getId(), "36A", null, 120);
        value(request, "new:46", "46A", null, 30);
        value(request, "new:59", "59A", null, 44);

        var preview = preview(request);
        assertThat(preview.path("housingTypes")).hasSize(3);
        apply(request, preview).andExpect(status().isOk());
        entities.flush(); entities.clear();

        assertThat(entities.find(HousingType.class, type.getId())).extracting(HousingType::getName, HousingType::getTotalHouseholdCount)
                .containsExactly("36A", 120);
        assertThat(entities.find(HousingType.class, joint.getId())).extracting(HousingType::getName, HousingType::getTotalHouseholdCount)
                .containsExactly("46A", 30);
        assertThat(typesNamed("59A")).extracting(HousingType::getExclusiveArea, HousingType::getTotalHouseholdCount)
                .containsExactly(tuple(new BigDecimal("59.9000"), 44));
    }

    @Test
    void 같은_면적의_새_주택형_여럿에는_주택형마다_공고_값을_따로_반영한다() throws Exception {
        var request = request();
        addType(request, "new:a", "59A1", 1).putObject("newHousingType").put("name", "59A1").put("exclusiveArea", new BigDecimal("59.9"));
        addType(request, "new:c", "59C", 2).putObject("newHousingType").put("name", "59C").put("exclusiveArea", new BigDecimal("59.9"));
        value(request, "new:a", null, "81.1", 10);
        value(request, "new:c", null, "82.2", 20);

        var preview = preview(request);
        apply(request, preview).andExpect(status().isOk());
        entities.flush(); entities.clear();
        var created = entities.createQuery("SELECT t FROM HousingType t WHERE t.housingComplex.id = :complex AND t.name IN ('59A1', '59C') ORDER BY t.name",
                HousingType.class).setParameter("complex", complex.getId()).getResultList();
        assertThat(created).extracting(HousingType::getName, HousingType::getSupplyArea, HousingType::getTotalHouseholdCount)
                .containsExactly(tuple("59A1", new BigDecimal("81.1000"), 10), tuple("59C", new BigDecimal("82.2000"), 20));
    }

    @Test
    void 공급표에_없는_주택형이나_같은_주택형에_두_번_보낸_공고_값은_거절한다() throws Exception {
        var request = request();
        value(request, "new:missing", "46A", null, 30);
        mvc.perform(post(root() + "/preview").with(user("admin").roles("ADMIN")).with(csrf())
                .contentType("application/json").content(request.toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("주택형이 없거나 중복")));

        var duplicate = request();
        value(duplicate, "row:" + row.getId(), "36A", null, 120);
        value(duplicate, "row:" + row.getId(), "36B", null, 121);
        mvc.perform(post(root() + "/preview").with(user("admin").roles("ADMIN")).with(csrf())
                .contentType("application/json").content(duplicate.toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("중복")));
    }

    private ObjectNode sheet(ObjectNode request) {
        return (ObjectNode) request.path("correction").path("sheet");
    }

    private ObjectNode firstType(ObjectNode request) {
        return (ObjectNode) sheet(request).path("housingTypes").get(0);
    }

    @Test
    void 반올림하면_면적이_같은_숫자_형명은_휴지통으로_옮기고_반올림해도_다르면_남긴다() throws Exception {
        var different = HousingTypeFixtures.createFromAnnouncement(complex, "source-37", "37", new BigDecimal("36.92"), null, null);
        entities.persist(different);
        entities.flush();
        var request = request();
        var input = firstType(request);
        input.putNull("housingTypeId");
        input.put("exclusiveArea", new BigDecimal("36.914"));
        input.putObject("newHousingType").put("name", "36A").put("exclusiveArea", new BigDecimal("36.914"));

        var preview = preview(request);
        assertThat(preview.path("supply").path("replacedHousingTypes").valueStream().map(JsonNode::asText).toList())
                .containsExactly("단지 '" + complex.getName() + "'의 주택타입 '36'(전용 36.91㎡)은(는) 공고문 주택타입 '36A'와(과) 같은 집이라 저장하면 휴지통으로 옮깁니다.");
        apply(request, preview).andExpect(status().isOk());
        entities.flush();
        assertThat(jdbc.queryForObject("SELECT admin_deleted FROM housing_types WHERE id = ?", Boolean.class, type.getId()))
                .isTrue();
        assertThat(jdbc.queryForObject("SELECT admin_deleted FROM housing_types WHERE id = ?", Boolean.class, different.getId()))
                .isFalse();
    }

    @Test
    void 전용면적을_읽지_못한_주택형도_기존_주택타입에_연결하면_저장한다() throws Exception {
        var request = request();
        firstType(request).put("housingTypeId", type.getId()).putNull("exclusiveArea").putNull("supplyArea");

        apply(request, preview(request)).andExpect(status().isOk());
        entities.flush();
        entities.clear();
        assertThat(entities.find(SupplyRow.class, row.getId()).getHousingType().getId()).isEqualTo(type.getId());
    }

    @Test
    void 공고와_연결한_주택형의_면적이_다르면_연결한_면적만_보고_다른_주택형을_지우지_않는다() throws Exception {
        var other = HousingTypeFixtures.createFromAnnouncement(complex, "source-36a", "36A", new BigDecimal("36.91"), null, 16);
        entities.persist(other);
        entities.flush();
        var request = request();
        firstType(request).put("housingTypeId", other.getId()).put("exclusiveArea", new BigDecimal("36.21"));

        var preview = preview(request);
        assertThat(preview.path("supply").path("replacedHousingTypes").size()).isZero();
        apply(request, preview).andExpect(status().isOk());
        entities.flush();
        assertThat(jdbc.queryForObject("SELECT admin_deleted FROM housing_types WHERE id = ?", Boolean.class, type.getId()))
                .isFalse();
    }

    @Test
    void 이번_공고만_쓰던_숫자_형명은_연결을_바꾸면_미리보기에서_알리고_휴지통으로_옮긴다() throws Exception {
        var request = request();
        var input = firstType(request);
        input.putNull("housingTypeId");
        input.putObject("newHousingType").put("name", "36A").put("exclusiveArea", new BigDecimal("36.91"));

        var preview = preview(request);
        assertThat(preview.path("supply").path("warnings").toString())
                .contains("주택타입 '36'(전용 36.91㎡)", "'36A'", "휴지통");
        apply(request, preview).andExpect(status().isOk());
        entities.flush();
        entities.clear();

        assertThat(entities.find(SupplyRow.class, row.getId()).getHousingType().getName()).isEqualTo("36A");
        assertThat(jdbc.queryForObject("SELECT admin_deleted FROM housing_types WHERE id = ?", Boolean.class, type.getId()))
                .isTrue();
    }

    @Test
    void 공고문_주택타입이_대신하는_숫자_형명_주택형을_휴지통으로_옮기고_연결했거나_공급행이_쓰거나_되살린_주택형은_남긴다() throws Exception {
        var replaced = HousingTypeFixtures.createFromAnnouncement(complex, "source-55", "55", new BigDecimal("55.9100"), null, 16);
        var restored = HousingTypeFixtures.createFromAnnouncement(complex, "source-59", "59", new BigDecimal("59.9"), null, null);
        var used = HousingTypeFixtures.createFromAnnouncement(complex, "source-84", "84", new BigDecimal("84.97"), null, null);
        var linked = HousingTypeFixtures.createFromAnnouncement(complex, "source-25", "25", new BigDecimal("25.96"), null, null);
        var areaNamed = HousingTypeFixtures.createFromAnnouncement(complex, "source-26", "26", new BigDecimal("26.37"), null, null);
        var observed = HousingTypeFixtures.createFromAnnouncement(complex, "source-58", "58", new BigDecimal("58.14"), null, null);
        entities.persist(replaced); entities.persist(restored); entities.persist(used); entities.persist(linked); entities.persist(areaNamed); entities.persist(observed);
        // 다른 공고의 공급행이 쓰는 숫자 형명은 옮기면 그 공급행의 연결이 끊기므로 남긴다.
        entities.persist(SupplyRowSeed.create(entities, new NotificationFixtures(entities, jdbc).announcement(), complex, used, 0,
                "다른 공고 단지", "84", null, null, SupplyCategory.NEW_SUPPLY));
        // 관리자가 휴지통에서 되살린 숫자 형명은 관리자 판단이라 다시 옮기지 않는다.
        restored.moveToTrash();
        ComplexHousingTypes.ofIncludingTrash(List.of(type, replaced, restored, used, linked, areaNamed, observed)).restore(restored);
        entities.flush();
        // 이전 공고 값을 반영한 숫자 형명은 공고문이 정한 주택타입이라 다른 공고가 같은 면적 주택형을 정해도 남긴다.
        jdbc.update("UPDATE housing_types SET announcement_observed_at = ? WHERE id = ?", Timestamp.from(POSTED_AT), observed.getId());
        entities.clear();
        long version = complex.getVersion();
        var request = request();
        addType(request, "new:55b", "55B", 1).putObject("newHousingType").put("name", "55B").put("exclusiveArea", new BigDecimal("55.91"));
        addType(request, "new:59a", "59A", 2).putObject("newHousingType").put("name", "59A").put("exclusiveArea", new BigDecimal("59.9"));
        // 공급표가 연결한 숫자 형명(36)은 같은 면적의 공고문 주택타입(36B)이 생겨도 남긴다.
        addType(request, "new:36b", "36B", 3).putObject("newHousingType").put("name", "36B").put("exclusiveArea", new BigDecimal("36.91"));
        addType(request, "new:84b", "84B", 4).putObject("newHousingType").put("name", "84B").put("exclusiveArea", new BigDecimal("84.97"));
        // 이번 저장에서 처음 연결하는(아직 공급행이 없는) 숫자 형명도 공급표가 연결했으므로 미리보기 안내에도 넣지 않고 남긴다.
        addType(request, "new:25", "25", 5).put("housingTypeId", linked.getId());
        addType(request, "new:25b", "25B", 6).putObject("newHousingType").put("name", "25B").put("exclusiveArea", new BigDecimal("25.96"));
        // 숫자가 다른 이름(면적으로 적은 '39.04')도 같은 면적이면 숫자 형명을 대신한다.
        addType(request, "new:58a", "58A", 8).putObject("newHousingType").put("name", "58A").put("exclusiveArea", new BigDecimal("58.14"));
        addType(request, "new:39", "39.04", 7).putObject("newHousingType").put("name", "39.04").put("exclusiveArea", new BigDecimal("26.37"));

        var preview = preview(request);
        assertThat(preview.path("supply").path("warnings").toString())
                .contains("주택타입 '55'(전용 55.91㎡)은(는) 공고문 주택타입 '55B'와(과) 같은 집이라 저장하면 휴지통으로 옮깁니다.",
                        "주택타입 '26'(전용 26.37㎡)은(는) 공고문 주택타입 '39.04'와(과) 같은 집이라 저장하면 휴지통으로 옮깁니다.")
                .doesNotContain("'59'", "'36'", "'84'", "'25'", "'58'");
        // 적용 확인 창이 문장 모양에 기대지 않도록 휴지통 이동 안내만 따로 내려준다.
        assertThat(preview.path("supply").path("replacedHousingTypes").valueStream().map(JsonNode::asText).toList())
                .containsExactlyInAnyOrder(
                        "단지 '" + complex.getName() + "'의 주택타입 '55'(전용 55.91㎡)은(는) 공고문 주택타입 '55B'와(과) 같은 집이라 저장하면 휴지통으로 옮깁니다.",
                        "단지 '" + complex.getName() + "'의 주택타입 '26'(전용 26.37㎡)은(는) 공고문 주택타입 '39.04'와(과) 같은 집이라 저장하면 휴지통으로 옮깁니다.");
        apply(request, preview).andExpect(status().isOk());
        entities.flush(); entities.clear();

        for (var trashed : List.of(replaced, areaNamed)) {
            assertThat(jdbc.queryForMap("SELECT admin_deleted, admin_modified FROM housing_types WHERE id = ?", trashed.getId()))
                    .containsEntry("admin_deleted", true).containsEntry("admin_modified", true);
        }
        assertThat(entities.find(HousingType.class, restored.getId())).isNotNull();
        assertThat(entities.find(HousingType.class, used.getId())).isNotNull();
        assertThat(entities.find(HousingType.class, linked.getId())).isNotNull();
        assertThat(entities.find(HousingType.class, observed.getId())).isNotNull();
        assertThat(entities.find(HousingType.class, type.getId())).isNotNull();
        assertThat(entities.find(HousingComplex.class, complex.getId()).getVersion()).isGreaterThan(version);
        assertThat(jdbc.queryForList("SELECT after_value FROM admin_data_changes WHERE resource_type='COMPLEX' "
                + "AND resource_id=? AND action='DELETE_HOUSING_TYPE_REPLACED' ORDER BY id", String.class, complex.getId()))
                .hasSize(2).first().asString().contains("\"id\":" + replaced.getId(), "\"deleted\":true", "'55B'");
    }

    /** 첫 주택형과 같은 단지에 새 주택형 줄을 더한다. */
    private ObjectNode addType(ObjectNode request, String key, String name, int displayOrder) {
        var first = firstType(request);
        var added = sheet(request).withArray("housingTypes").addObject().put("key", key).put("complexName",
                first.path("complexName").asText()).put("housingComplexId", complex.getId()).put("name", name)
                .put("category", "NEW_SUPPLY").put("displayOrder", displayOrder);
        added.putNull("id");
        return added;
    }

    private String keyOf(ObjectNode request, HousingType linked) {
        return sheet(request).path("housingTypes").valueStream()
                .filter(input -> input.path("housingTypeId").asLong() == linked.getId()).findFirst().orElseThrow()
                .path("key").asText();
    }

    private List<HousingType> typesNamed(String name) {
        return entities.createQuery("SELECT t FROM HousingType t WHERE t.housingComplex.id = :complex AND t.name = :name",
                HousingType.class).setParameter("complex", complex.getId()).setParameter("name", name).getResultList();
    }

    private String root() {
        return "/api/admin/announcements/" + announcement.getId() + "/json-corrections";
    }

    private ObjectNode request() throws Exception {
        var state = json.readTree(mvc.perform(get(root()).with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("data");
        var document = (ObjectNode) json.readTree(new ClassPathResource("announcement/import-v1-valid.json").getInputStream());
        ((ObjectNode) document.get("announcement")).put("name", "PDF로 확인한 공고");
        var request = json.createObjectNode();
        request.put("snapshotToken", state.path("snapshotToken").asText());
        request.set("document", document);
        request.putArray("fields");
        request.putArray("schedules");
        request.putArray("attachments");
        var correction = request.putObject("correction");
        correction.put("operationId", UUID.randomUUID().toString());
        correction.put("snapshotToken", state.path("supply").path("snapshotToken").asText());
        correction.put("reason", "공식 공고문에서 확인");
        correction.put("sourceUrl", "https://example.com/notice");
        correction.putNull("sourcePage");
        correction.set("sheet", SupplySheetInputs.json(state.path("supply").path("sheet")));
        request.putArray("housingTypeValues");
        return request;
    }

    private ObjectNode value(ObjectNode request, String rowKey, String name, String supplyArea, Integer householdCount) {
        var value = request.withArray("housingTypeValues").addObject().put("rowKey", rowKey).put("name", name);
        if (supplyArea == null) { value.putNull("supplyArea"); } else { value.put("supplyArea", new BigDecimal(supplyArea)); }
        value.put("householdCount", householdCount);
        return value;
    }

    private JsonNode preview(ObjectNode request) throws Exception {
        return json.readTree(mvc.perform(post(root() + "/preview")
                .with(user("admin").roles("ADMIN")).with(csrf()).contentType("application/json")
                .content(request.toString())).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString()).get("data");
    }

    private ResultActions apply(ObjectNode request, JsonNode preview) throws Exception {
        var body = json.createObjectNode();
        body.set("request", request);
        body.put("confirmationToken", preview.path("confirmationToken").asText());
        return mvc.perform(post(root()).with(user("admin").roles("ADMIN")).with(csrf())
                .contentType("application/json").content(body.toString()));
    }
}
