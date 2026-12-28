package com.toadzip.backend.announcement.result;

import static com.toadzip.backend.announcement.result.domain.PurchasedRentalProgram.NEWLYWED;
import static com.toadzip.backend.announcement.result.domain.PurchasedRentalProgram.YOUTH;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementFixture;
import com.toadzip.backend.announcement.domain.AnnouncementPublicationType;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.announcement.result.domain.Cutline;
import com.toadzip.backend.announcement.result.domain.PublishedRecruitmentResult;
import com.toadzip.backend.announcement.result.domain.PurchasedRentalProgram;
import com.toadzip.backend.announcement.result.domain.RecruitmentPlace;
import com.toadzip.backend.announcement.result.domain.RecruitmentResult;
import com.toadzip.backend.announcement.result.repository.RecruitmentResultRepository;
import com.toadzip.backend.global.config.IntegrationTest;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.RentalType;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** 저장된 지난 모집 결과를 같은 유형·같은 시군구의 공고에서 로그인 없이 보여 준다. */
@IntegrationTest
class PastResultIntegrationTest {

    private static final LocalDate POSTED = LocalDate.of(2026, 12, 1);

    @Autowired private RecruitmentResultRepository results;
    @Autowired private AnnouncementRepository announcements;
    @Autowired private JdbcClient jdbc;
    @Autowired private MockMvc mockMvc;

    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbc.sql("TRUNCATE announcements, housing_complexes, recruitment_results CASCADE").update();
    }

    @Test
    void 지난_결과를_신청할_곳의_이름과_시군구로_찾아_로그인_없이_보여_준다() throws Exception {
        stored(result(YOUTH, "2026-09-01", "전북특별자치도", "전주시", "전주 (덕진)", 3, 129,
                        cutline("2순위", 8), cutline("2순위", 5)),
                result(YOUTH, "2026-09-01", "전북특별자치도", "전주시", "전주 완산", 2, 0),
                result(YOUTH, "2025-06-01", "전북특별자치도", "전주시", "전주덕진", 1, 9, null,
                        cutline("3순위", null)),
                result(NEWLYWED, "2026-09-01", "전북특별자치도", "전주시", "전주덕진", 7, 7),
                result(YOUTH, "2026-09-01", "경상남도", "창원시", "창원", 5, 5));
        long announcementId = announcement("[전북] 청년 매입임대주택 예비입주자 모집");
        unit(announcementId, "전주덕진", "전북특별자치도 전주시 덕진구 백제대로 1", false);

        pastResults(announcementId).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.program").value("YOUTH"))
                .andExpect(jsonPath("$.data.dataDate").value("2026-11-10"))
                .andExpect(jsonPath("$.data.units.length()").value(1))
                .andExpect(jsonPath("$.data.units[0].unitName").value("전주덕진"))
                .andExpect(jsonPath("$.data.units[0].districtName").value("전북특별자치도 전주시"))
                .andExpect(jsonPath("$.data.units[0].rounds[*].announcementDate", contains("2026-09-01", "2025-06-01")))
                .andExpect(jsonPath("$.data.units[0].rounds[0].recruitCount").value(3))
                .andExpect(jsonPath("$.data.units[0].rounds[0].applicantCount").value(129))
                .andExpect(jsonPath("$.data.units[0].rounds[0].results[0].winner.score").value(8))
                .andExpect(jsonPath("$.data.units[0].rounds[0].results[0].waitlist.score").value(5))
                .andExpect(jsonPath("$.data.units[0].rounds[1].results[0].winner").doesNotExist())
                .andExpect(jsonPath("$.data.units[0].rounds[1].results[0].waitlist.rank").value("3순위"))
                .andExpect(jsonPath("$.data.units[0].rounds[1].results[0].waitlist.score").doesNotExist())
                .andExpect(jsonPath("$.data.districts.length()").value(1))
                .andExpect(jsonPath("$.data.districts[0].rounds[0].recruitCount").value(5))
                .andExpect(jsonPath("$.data.districts[0].rounds[0].applicantCount").value(129))
                .andExpect(jsonPath("$.data.districts[0].rounds[0].results[*].unitName", contains("전주 (덕진)", "전주 완산")));
    }

    @Test
    void 이_공고와_그_뒤에_모집한_결과와_관리자가_뺀_신청할_곳은_보이지_않는다() throws Exception {
        stored(result(YOUTH, "2026-12-01", "경상남도", "창원시", "창원", 5, 50),
                result(YOUTH, "2026-09-01", "경상남도", "김해시", "김해", 5, 50));
        long announcementId = announcement("[경남] 청년 매입임대주택 예비입주자 모집");
        unit(announcementId, "창원", "경상남도 창원시 성산구 중앙대로 1", false);
        unit(announcementId, "김해", "경상남도 김해시 가야로 1", true);

        pastResults(announcementId).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.units").isEmpty()).andExpect(jsonPath("$.data.districts").isEmpty());
    }

    @Test
    void 결과를_공개하지_않는_유형은_비어_있고_공개하지_않은_공고는_찾을_수_없다() throws Exception {
        stored(result(YOUTH, "2026-09-01", "경상남도", "창원시", "창원", 5, 50));
        long general = announcement("[경남] 기존주택 일반 매입임대 모집");
        unit(general, "창원", "경상남도 창원시 성산구 중앙대로 1", false);
        Announcement trashed = announcements.save(AnnouncementFixture.announcement()
                .name("[경남] 청년 매입임대주택 모집").supplyType(RentalType.PURCHASED_RENTAL).trashed().build());
        Announcement unpublished = announcements.save(AnnouncementFixture.unconfirmed("LH:RESULT-UNPUBLISHED",
                "[경남] 청년 매입임대주택 모집", AgencyCode.LH, POSTED, "https://apply.lh.or.kr"));

        pastResults(general).andExpect(status().isOk()).andExpect(jsonPath("$.data.program").doesNotExist())
                .andExpect(jsonPath("$.data.units").isEmpty());
        for (long announcementId : List.of(trashed.getId(), unpublished.getId(), 0L)) {
            pastResults(announcementId).andExpect(status().isNotFound());
        }
    }

    @Test
    void 최근_다섯_번까지만_보인다() throws Exception {
        stored(Stream.of("2026-08-01", "2026-06-01", "2026-04-01", "2026-02-01", "2025-12-01", "2025-10-01")
                .map(announced -> result(YOUTH, announced, "경상남도", "창원시", "창원", 5, 50))
                .toArray(RecruitmentResult[]::new));
        long announcementId = announcement("[경남] 청년 매입임대주택 예비입주자 모집");
        unit(announcementId, "창원", "경상남도 창원시 성산구 중앙대로 1", false);

        pastResults(announcementId).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.units[0].rounds.length()").value(5))
                .andExpect(jsonPath("$.data.units[0].rounds[4].announcementDate").value("2025-12-01"))
                .andExpect(jsonPath("$.data.districts[0].rounds.length()").value(5));
    }

    @Test
    void 매입임대가_아니거나_LH가_아닌_공고는_이름에_유형이_있어도_비어_있다() throws Exception {
        stored(result(NEWLYWED, "2026-09-01", "경상남도", "창원시", "창원", 5, 50));
        long happyHousing = announcements.save(AnnouncementFixture.announcement().name("창원 신혼희망타운 행복주택 모집")
                .postedDate(POSTED).supplyType(RentalType.HAPPY_HOUSING).build()).getId();
        long otherAgency = announcements.save(AnnouncementFixture.announcement().name("신혼부부 매입임대주택 모집")
                .postedDate(POSTED).supplyType(RentalType.PURCHASED_RENTAL).provider(AgencyCode.GH).build()).getId();
        unit(happyHousing, "창원", "경상남도 창원시 성산구 중앙대로 1", false);
        unit(otherAgency, "창원", "경상남도 창원시 성산구 중앙대로 1", false);

        for (long announcementId : List.of(happyHousing, otherAgency)) {
            pastResults(announcementId).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.program").doesNotExist())
                    .andExpect(jsonPath("$.data.districts").isEmpty());
        }
    }

    @Test
    void 정정공고는_처음_공고한_날보다_앞선_결과만_지난_결과로_본다() throws Exception {
        stored(result(YOUTH, "2026-08-27", "경상남도", "창원시", "창원", 5, 50),
                result(YOUTH, "2026-05-27", "경상남도", "창원시", "창원", 4, 20));
        Announcement original = announcements.save(AnnouncementFixture.announcement().name("[경남] 청년 매입임대주택 모집")
                .postedDate(LocalDate.of(2026, 8, 27)).supplyType(RentalType.PURCHASED_RENTAL).build());
        long corrected = announcements.save(AnnouncementFixture.announcement()
                .name("[정정공고][경남] 청년 매입임대주택 모집")
                .revisionOf(original, original.getSourceAnnouncementIdentifier(), AnnouncementPublicationType.CORRECTION)
                .postedDate(LocalDate.of(2026, 9, 4)).supplyType(RentalType.PURCHASED_RENTAL).build()).getId();
        unit(corrected, "창원", "경상남도 창원시 성산구 중앙대로 1", false);

        pastResults(corrected).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.units[0].rounds[*].announcementDate", contains("2026-05-27")));
    }

    private void stored(RecruitmentResult... published) {
        results.saveAll(Stream.of(published)
                .map(result -> new PublishedRecruitmentResult(result, LocalDate.of(2026, 11, 10))).toList());
    }

    private static RecruitmentResult result(PurchasedRentalProgram program, String announced, String province,
            String district, String unit, int recruits, int applicants) {
        return result(program, announced, province, district, unit, recruits, applicants, null, null);
    }

    private static RecruitmentResult result(PurchasedRentalProgram program, String announced, String province,
            String district, String unit, int recruits, int applicants, Cutline winner, Cutline waitlist) {
        return new RecruitmentResult(program, "지난 모집", LocalDate.parse(announced),
                new RecruitmentPlace(province, district), unit, 1, recruits, applicants, LocalDate.of(2026, 10, 20),
                winner, waitlist);
    }

    private static Cutline cutline(String rank, Integer score) {
        return new Cutline(rank, score);
    }

    private long announcement(String name) {
        return announcements.save(AnnouncementFixture.announcement().name(name).postedDate(POSTED)
                .supplyType(RentalType.PURCHASED_RENTAL).build()).getId();
    }

    private void unit(long announcementId, String name, String roadAddress, boolean excluded) {
        long buildingId = jdbc.sql("""
                INSERT INTO housing_complexes (source_complex_identifier, name, admin_deleted, supply_type, provider,
                    road_address, pnu, legal_dong_code, province_code, city_county_district_code, latitude, longitude,
                    total_household_count, parking_space_count)
                VALUES (:identifier, '건물', false, 'PURCHASED_RENTAL', 'LH', :address, 'pnu', '11110', '41', '590',
                    37.2, 127.1, 10, 10) RETURNING id
                """).param("identifier", "RESULT-" + UUID.randomUUID()).param("address", roadAddress)
                .query(Long.class).single();
        long unitId = jdbc.sql("""
                INSERT INTO announcement_complexes (announcement_id, source_complex_name, created_at)
                VALUES (:announcement, :name, CURRENT_TIMESTAMP) RETURNING id
                """).param("announcement", announcementId).param("name", name).query(Long.class).single();
        jdbc.sql("INSERT INTO announcement_complex_links (announcement_complex_id, housing_complex_id) VALUES (?, ?)")
                .params(unitId, buildingId).update();
        jdbc.sql("""
                INSERT INTO supply_rows (announcement_id, announcement_complex_id, display_order, housing_type_name,
                    supply_pnu, supply_category, admin_excluded)
                VALUES (:announcement, :unit, 1, '26형', 'pnu', 'NEW_SUPPLY', :excluded)
                """).param("announcement", announcementId).param("unit", unitId).param("excluded", excluded).update();
    }

    private ResultActions pastResults(long announcementId) throws Exception {
        return mockMvc.perform(get("/api/v1/announcements/{id}/past-results", announcementId));
    }
}
