package com.toadzip.backend.feedback.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.user.domain.User;
import com.toadzip.backend.user.repository.UserRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = "spring.main.web-application-type=servlet")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class AdminFeedbackControllerIntegrationTest {

    @Autowired private UserRepository users;

    private static final String ENDPOINT = "/api/admin/feedback";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcClient jdbc;

    @Test
    void 관리자는_의견_전체_내용과_UTC_접수시각을_최신순으로_확인한다() throws Exception {
        feedback("어제 의견", "2026-10-06T10:00:00Z");
        long second = feedback("같은 시각 먼저 작성", "2026-10-07T10:00:00Z");
        long latest = feedback("최신 의견\n두 번째 줄", "2026-10-07T10:00:00Z");

        mockMvc.perform(get(ENDPOINT).with(user("admin").roles("ADMIN")).param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].id").value(latest))
                .andExpect(jsonPath("$.data.items[0].content").value("최신 의견\n두 번째 줄"))
                .andExpect(jsonPath("$.data.items[0].surveyAnswer").doesNotExist())
                .andExpect(jsonPath("$.data.items[0].createdAt").value("2026-10-07T10:00:00Z"))
                .andExpect(jsonPath("$.data.totalElements").value(3))
                .andExpect(jsonPath("$.data.totalPages").value(3))
                .andExpect(jsonPath("$.data.hasNext").value(true));
        mockMvc.perform(get(ENDPOINT).with(user("admin").roles("ADMIN")).param("page", "1").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].id").value(second));
    }

    @Test
    void 의견_본문을_검색하고_와일드카드를_문자로_취급한다() throws Exception {
        feedback("검색에서 100%_! 표시가 안 돼요", "2026-10-07T10:00:00Z");
        feedback("100회 검색", "2026-10-07T10:00:00Z");

        mockMvc.perform(get(ENDPOINT).with(user("admin").roles("ADMIN")).param("keyword", "  %_!  "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].content").value("검색에서 100%_! 표시가 안 돼요"));
    }

    @Test
    void 검색은_대소문자를_구분하지_않는다() throws Exception {
        feedback("CS 개선 의견", "2026-10-07T10:00:00Z");

        mockMvc.perform(get(ENDPOINT).with(user("admin").roles("ADMIN")).param("keyword", "cs"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(1));
    }

    @Test
    void 없는_검색결과는_빈_목록을_반환한다() throws Exception {
        mockMvc.perform(get(ENDPOINT).with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isEmpty())
                .andExpect(jsonPath("$.data.totalPages").value(0));
    }

    @Test
    void 범위_밖_페이지에도_검색된_건수를_유지한다() throws Exception {
        feedback("개선 요청", "2026-10-07T10:00:00Z");

        mockMvc.perform(get(ENDPOINT).with(user("admin").roles("ADMIN")).param("page", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isEmpty())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.hasNext").value(false));
    }

    @Test
    void 매우_큰_페이지도_검색된_건수를_유지하며_빈_목록을_반환한다() throws Exception {
        feedback("검색 개선 요청", "2026-10-07T10:00:00Z");
        feedback("기타 의견", "2026-10-07T10:00:00Z");

        mockMvc.perform(get(ENDPOINT).with(user("admin").roles("ADMIN"))
                        .param("page", "2147483647").param("size", "100").param("keyword", "검색"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isEmpty())
                .andExpect(jsonPath("$.data.page").value(2147483647))
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.totalPages").value(1))
                .andExpect(jsonPath("$.data.hasNext").value(false));
    }

    @Test
    void 비로그인_사용자는_의견을_조회하지_못한다() throws Exception {
        mockMvc.perform(get(ENDPOINT)).andExpect(status().isUnauthorized());
    }

    @Test
    void 일반_회원은_의견을_조회하지_못한다() throws Exception {
        long memberId = users.saveAndFlush(User.create(
                "authorization-test:" + UUID.randomUUID(), LocalDateTime.now())).getId();
        mockMvc.perform(get(ENDPOINT).with(user(Long.toString(memberId)).roles("USER"))).andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @CsvSource({"page,-1", "size,0", "size,101", "page,abc"})
    void 잘못된_페이지_조건을_거절한다(String name, String value) throws Exception {
        mockMvc.perform(get(ENDPOINT).with(user("admin").roles("ADMIN")).param(name, value))
                .andExpect(status().isBadRequest());
    }

    @Test
    void 검색어_길이를_제한한다() throws Exception {
        mockMvc.perform(get(ENDPOINT).with(user("admin").roles("ADMIN")).param("keyword", "가".repeat(201)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void 인증된_처리자와_결과를_기록하고_상태로_검색하며_오래된_수정을_거절한다() throws Exception {
        long id = feedback("연결 오류", "2026-10-07T10:00:00Z");
        mockMvc.perform(get(ENDPOINT + "/" + id).with(user("operator").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.surveyAnswer").doesNotExist());
        String body = """
                {"version":0,"status":"DONE","note":"공고 연결을 수정하고 공개 결과 확인",
                 "relatedResource":"","relatedId":null}
                """;
        mockMvc.perform(put(ENDPOINT + "/" + id).with(user("operator").roles("ADMIN")).with(csrf())
                        .contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("DONE"))
                .andExpect(jsonPath("$.data.version").value(1)).andExpect(jsonPath("$.data.actor").value("operator"))
                .andExpect(jsonPath("$.data.processedAt").isNotEmpty())
                .andExpect(jsonPath("$.data.surveyAnswer").doesNotExist());
        mockMvc.perform(get(ENDPOINT + "/" + id).with(user("operator").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.surveyAnswer").doesNotExist());
        mockMvc.perform(get(ENDPOINT).with(user("operator").roles("ADMIN")).param("status", "DONE"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(1));
        mockMvc.perform(get(ENDPOINT).with(user("operator").roles("ADMIN")).param("status", "OPEN"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(0));
        mockMvc.perform(put(ENDPOINT + "/" + id).with(user("operator").roles("ADMIN")).with(csrf())
                        .contentType("application/json").content(body)).andExpect(status().isConflict());
        assertThat(jdbc.sql("SELECT count(*) FROM admin_data_changes "
                + "WHERE resource_type='FEEDBACK' AND resource_id=:id").param("id", id)
                .query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void 완료나_보류에는_결과와_이유가_필요하고_실패는_상태를_바꾸지_않는다() throws Exception {
        long id = feedback("처리할 의견", "2026-10-07T10:00:00Z");
        for (String state : List.of("DONE", "ON_HOLD")) {
            mockMvc.perform(put(ENDPOINT + "/" + id).with(user("operator").roles("ADMIN")).with(csrf())
                            .contentType("application/json").content("""
                                    {"version":0,"status":"%s","note":"", "relatedResource":""}
                                    """.formatted(state))).andExpect(status().isBadRequest());
        }
        mockMvc.perform(get(ENDPOINT + "/" + id).with(user("operator").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("OPEN"));
    }

    @Test
    void 의견_처리_쓰기에도_CSRF를_적용한다() throws Exception {
        long id = feedback("처리할 의견", "2026-10-07T10:00:00Z");
        mockMvc.perform(put(ENDPOINT + "/" + id).with(user("operator").roles("ADMIN"))
                        .contentType("application/json").content("""
                                {"version":0,"status":"IN_PROGRESS","note":"확인 중", "relatedResource":""}
                                """)).andExpect(status().isForbidden());
    }

    @Test
    void 설문만_남긴_본문이_빈_기존_의견도_조회하고_처리할_수_있다() throws Exception {
        long id = feedback("", "2026-11-04T10:00:00Z");
        mockMvc.perform(get(ENDPOINT).with(user("operator").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items[0].content").value(""));
        mockMvc.perform(get(ENDPOINT + "/" + id).with(user("operator").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.content").value(""));
        mockMvc.perform(put(ENDPOINT + "/" + id).with(user("operator").roles("ADMIN")).with(csrf())
                        .contentType("application/json").content("""
                                {"version":0,"status":"DONE","note":"설문 응답만 있어 확인 완료",
                                 "relatedResource":"","relatedId":null}
                                """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("DONE"))
                .andExpect(jsonPath("$.data.content").value(""));
    }

    @Test
    void 상태별_건수와_전체_건수를_한_번에_반환하고_없는_상태는_0이다() throws Exception {
        feedback("접수 1", "2026-10-07T10:00:00Z");
        feedback("접수 2", "2026-10-07T10:00:00Z");
        feedback("진행", "2026-10-07T10:00:00Z", "IN_PROGRESS");
        feedback("완료", "2026-10-07T10:00:00Z", "DONE");

        mockMvc.perform(get(ENDPOINT + "/counts").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.OPEN").value(2))
                .andExpect(jsonPath("$.data.IN_PROGRESS").value(1))
                .andExpect(jsonPath("$.data.ON_HOLD").value(0))
                .andExpect(jsonPath("$.data.DONE").value(1))
                .andExpect(jsonPath("$.data.total").value(4));
    }

    @Test
    void 의견이_없어도_모든_상태_건수가_0으로_내려간다() throws Exception {
        mockMvc.perform(get(ENDPOINT + "/counts").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.OPEN").value(0))
                .andExpect(jsonPath("$.data.IN_PROGRESS").value(0))
                .andExpect(jsonPath("$.data.ON_HOLD").value(0))
                .andExpect(jsonPath("$.data.DONE").value(0))
                .andExpect(jsonPath("$.data.total").value(0));
    }

    @Test
    void 상태별_건수는_검색어_조건만_반영하고_대소문자와_와일드카드를_목록과_같게_처리한다() throws Exception {
        feedback("CS 개선 100%_! 표시", "2026-10-07T10:00:00Z", "ON_HOLD");
        feedback("cs 개선 요청", "2026-10-07T10:00:00Z");
        feedback("100회 검색", "2026-10-07T10:00:00Z", "ON_HOLD");

        mockMvc.perform(get(ENDPOINT + "/counts").with(user("admin").roles("ADMIN")).param("keyword", " Cs "))
                .andExpect(jsonPath("$.data.OPEN").value(1))
                .andExpect(jsonPath("$.data.ON_HOLD").value(1))
                .andExpect(jsonPath("$.data.total").value(2));
        mockMvc.perform(get(ENDPOINT + "/counts").with(user("admin").roles("ADMIN")).param("keyword", "%_!"))
                .andExpect(jsonPath("$.data.OPEN").value(0))
                .andExpect(jsonPath("$.data.ON_HOLD").value(1))
                .andExpect(jsonPath("$.data.total").value(1));
    }

    @Test
    void 상태별_건수는_관리자만_조회하고_검색어_길이를_제한한다() throws Exception {
        mockMvc.perform(get(ENDPOINT + "/counts")).andExpect(status().isUnauthorized());
        long memberId = users.saveAndFlush(User.create(
                "authorization-test:" + UUID.randomUUID(), LocalDateTime.now())).getId();
        mockMvc.perform(get(ENDPOINT + "/counts").with(user(Long.toString(memberId)).roles("USER")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(ENDPOINT + "/counts").with(user("admin").roles("ADMIN")).param("keyword", "가".repeat(201)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void 처리_저장은_사용자가_붙인_관련_대상을_바꾸지_않는다() throws Exception {
        long id = jdbc.sql("""
                INSERT INTO feedback (content, created_at, related_resource, related_id)
                VALUES ('공고 정보가 달라요', '2026-10-07T10:00:00Z'::timestamptz, 'ANNOUNCEMENT', 77) RETURNING id
                """).query(Long.class).single();
        mockMvc.perform(put(ENDPOINT + "/" + id).with(user("operator").roles("ADMIN")).with(csrf())
                        .contentType("application/json").content("""
                                {"version":0,"status":"IN_PROGRESS","note":"확인 중",
                                 "relatedResource":"","relatedId":null}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.data.relatedResource").value("ANNOUNCEMENT"))
                .andExpect(jsonPath("$.data.relatedId").value(77))
                .andExpect(jsonPath("$.data.relatedName").value((Object) null));
        assertThat(jdbc.sql(
                "SELECT related_resource || ':' || related_id FROM feedback WHERE id = :id")
                .param("id", id).query(String.class).single()).isEqualTo("ANNOUNCEMENT:77");
    }

    private long feedback(String content, String createdAt, String status) {
        return jdbc.sql("""
                INSERT INTO feedback (content, created_at, status) VALUES (:content, :createdAt::timestamptz, :status)
                RETURNING id
                """).param("content", content).param("createdAt", createdAt).param("status", status)
                .query(Long.class).single();
    }

    private long feedback(String content, String createdAt) {
        return jdbc.sql("""
                INSERT INTO feedback (content, created_at) VALUES (:content, :createdAt::timestamptz) RETURNING id
                """).param("content", content).param("createdAt", createdAt).query(Long.class).single();
    }
}
