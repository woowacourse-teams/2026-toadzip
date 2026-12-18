package com.toadzip.backend.global.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import com.toadzip.backend.user.domain.User;
import com.toadzip.backend.user.repository.UserRepository;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 보안 설정에 등록하지 않은 새 API가 닫히는지 실제 컨트롤러로 확인한다. 이 테스트에만 둔 컨트롤러를 공개 경로와 같은 접두어 아래
 * 매핑해, 넓은 공개 규칙이 새 API를 열지 않는지도 함께 본다. 받는 컨트롤러가 없는 경로는 찾을 수 없음으로 답해야 한다.
 */
@SpringBootTest(properties = "spring.main.web-application-type=servlet")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(UnregisteredApiSecurityTest.UnregisteredController.class)
class UnregisteredApiSecurityTest {

    private static final String UNDER_SEO_PAGES = "/api/v1/seo/pages/previews/1";
    private static final String UNDER_COMPLEXES = "/api/v1/complexes/1/unregistered";
    /** 공개 공고 상세(`/api/v1/announcements/{announcementId}`)의 경로 변수 자리에 들어가는 고정 경로. */
    private static final String BESIDE_PUBLIC_DETAIL = "/api/v1/announcements/unregistered-export";

    @Autowired private MockMvc mvc;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private UserRepository users;

    @Test
    void 등록하지_않은_API는_로그인_없이_부르면_로그인이_필요하다고_답한다() {
        assertThat(status(get(UNDER_SEO_PAGES))).isEqualTo(401);
        assertThat(status(get(UNDER_COMPLEXES))).isEqualTo(401);
        assertThat(status(head(UNDER_COMPLEXES))).isEqualTo(401);
    }

    /** 공개 여부는 경로 문자열이 아니라 MVC가 고른 매핑으로 판정하므로, 공개 경로 변수와 겹치는 새 고정 경로는 공개되지 않는다. */
    @Test
    void 공개_경로_변수와_겹치는_등록하지_않은_API는_거절하고_공개_API는_그대로_열려_있다() {
        assertThat(status(get(BESIDE_PUBLIC_DETAIL))).isEqualTo(401);
        assertThat(status(head(BESIDE_PUBLIC_DETAIL))).isEqualTo(401);
        assertThat(status(get("/api/v1/announcements/1"))).isNotIn(401, 403);
        assertThat(status(head("/api/v1/announcements/1"))).isNotIn(401, 403);
    }

    /** 경로는 맞지만 받는 형식이 다르거나 OPTIONS로 부른 요청도 컨트롤러가 있는 것으로 보고 거절한다. */
    @Test
    void 등록하지_않은_API를_다른_형식이나_OPTIONS로_불러도_거절한다() {
        assertThat(status(get(UNDER_COMPLEXES).accept(MediaType.IMAGE_PNG))).isEqualTo(401);
        assertThat(status(options(UNDER_COMPLEXES))).isEqualTo(401);
    }

    /** 경로는 있는데 메서드가 다른 요청도 컨트롤러가 있는 것으로 보고 거절한다. */
    @Test
    void 등록하지_않은_API를_다른_메서드로_불러도_거절한다() {
        assertThat(status(post(UNDER_COMPLEXES).with(csrf()))).isEqualTo(401);
    }

    /** 공개 경로(GET 지역 검색)에 새 메서드 핸들러를 등록 없이 만들면 그 메서드는 닫히고, 공개 GET은 그대로 열려 있다. */
    @Test
    void 공개_경로에_등록_없이_추가한_다른_메서드_API는_거절한다() {
        assertThat(status(post("/api/v1/regions").with(csrf()))).isEqualTo(401);
        assertThat(status(get("/api/v1/regions").param("keyword", "seoul"))).isEqualTo(200);
    }

    /** 세션 필터가 회원을 DB에서 다시 확인하므로 실제 회원·관리자를 저장해 부르고, 끝나면 되돌린다. */
    @Test
    void 등록하지_않은_API는_회원이나_관리자로_로그인해도_거절한다() {
        new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
            String memberId = users.save(User.create("unregistered-api-member", LocalDateTime.now())).getId().toString();
            User admin = User.create("unregistered-api-admin", LocalDateTime.now());
            admin.grantAdmin();
            String adminId = users.save(admin).getId().toString();

            assertThat(status(get(UNDER_COMPLEXES).with(user(memberId).roles("USER")))).isEqualTo(403);
            assertThat(status(get(UNDER_SEO_PAGES).with(user(memberId).roles("USER")))).isEqualTo(403);
            assertThat(status(get(UNDER_COMPLEXES).with(user(adminId).roles("USER", "ADMIN")))).isEqualTo(403);
            transaction.setRollbackOnly();
        });
    }

    /** 관리자 API가 아니면 관리자 로그인·권한을 요구하는 문구를 보이지 않는다. 관리자 경로 문구는 관리자 인증 테스트가 본다. */
    @Test
    void 관리자_API가_아닌_거절은_관리자를_요구하지_않는_문구로_답한다() {
        new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
            String memberId = users.save(User.create("unregistered-api-message", LocalDateTime.now())).getId().toString();

            assertThat(message(get(UNDER_COMPLEXES))).isEqualTo("로그인이 필요합니다.");
            assertThat(message(get(UNDER_COMPLEXES).with(user(memberId).roles("USER")))).isEqualTo("권한이 필요합니다.");
            transaction.setRollbackOnly();
        });
    }

    @Test
    void 받는_컨트롤러가_없는_경로는_찾을_수_없음으로_답한다() {
        assertThat(status(get("/api/v1/complexes/1/unregistered/more"))).isEqualTo(404);
        assertThat(status(get("/api/v1/seo/pages/previews"))).isEqualTo(404);
    }

    private int status(MockHttpServletRequestBuilder request) {
        try {
            return mvc.perform(request).andReturn().getResponse().getStatus();
        } catch (Exception exception) {
            throw new IllegalStateException("요청을 보내지 못했습니다.", exception);
        }
    }

    private String message(MockHttpServletRequestBuilder request) {
        try {
            String body = mvc.perform(request).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            return JsonPath.read(body, "$.message");
        } catch (Exception exception) {
            throw new IllegalStateException("요청을 보내지 못했습니다.", exception);
        }
    }

    /** 보안 설정 어디에도 등록하지 않은 API. 컴포넌트 검색에서 빠지므로 이 테스트의 컨텍스트에만 생긴다. */
    @RestController
    static class UnregisteredController {

        @GetMapping("/api/v1/seo/pages/previews/{id}")
        String preview(@PathVariable long id) {
            return "preview " + id;
        }

        @GetMapping(path = "/api/v1/complexes/{complexId}/unregistered", produces = MediaType.APPLICATION_JSON_VALUE)
        String unregistered(@PathVariable long complexId) {
            return "\"unregistered " + complexId + "\"";
        }

        @PostMapping("/api/v1/regions")
        String createRegion() {
            return "created";
        }

        @GetMapping("/api/v1/announcements/unregistered-export")
        String export() {
            return "export";
        }
    }
}
