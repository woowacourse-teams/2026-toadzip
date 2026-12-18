package com.toadzip.backend.global.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.toadzip.backend.user.domain.User;
import com.toadzip.backend.user.repository.UserRepository;
import java.security.Principal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * 로그인 없이 부른 요청을 API마다 거절하는지(401·403) 받는지 고정한다. 보안 설정이나 로그인 사용자 주입을 바꿔도 닫힌 API는 닫히고
 * 열린 API는 열려 있어야 한다. 보안 설정은 등록하지 않은 경로를 거절하므로(`anyRequest().denyAll()`), 새 API를 공개 경로나 역할 규칙에
 * 등록하지 않으면 로그인 없이 거절되어 아래 사용자 API 목록 검사에서 잡힌다.
 */
@SpringBootTest(properties = "spring.main.web-application-type=servlet")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AuthenticatedEndpointSecurityTest {

    /** 로그인하지 않아도 부를 수 있고, 로그인했으면 사용자를 함께 쓰는 API. 키는 "컨트롤러#메서드"다. */
    private static final Map<String, String> OPTIONAL_LOGIN = Map.of(
            "PrivacyController#context", "비회원도 분석 동의 상태를 읽는다",
            "PrivacyController#prepareGuest", "비회원 전용(로그인했으면 거절)",
            "PrivacyController#chooseGuest", "비회원 전용(로그인했으면 거절)",
            "NotificationInterestController#record", "비회원 관심 신호도 모으고, 회원이면 사용자와 잇는다",
            "AnnouncementViewController#recordView", "비회원 조회도 세고, 회원이면 사용자와 잇는다");

    /**
     * 오류 화면은 실패한 요청의 오류 전달로만 응답하고, 직접 부르면 로그인 여부와 상관없이 거절한다.
     */
    private static final Set<String> DENIED_FOR_EVERYONE = Set.of(
            "BasicErrorController#error",
            "BasicErrorController#errorHtml");

    /**
     * 관리자 API(/api/admin)가 아니면서 회원만 부르는 API 전부. 로그인 없이 부르면 거절하고 회원으로 부르면 거절하지 않는다. 이
     * 목록과 {@link #DENIED_FOR_EVERYONE} 밖의 사용자 API는 로그인 없이 열려 있어야 한다.
     */
    private static final Set<String> CLOSED_USER_API = Set.of(
            "BasicComparisonController#detail",
            "BasicComparisonController#summary",
            "BookmarkController#list",
            "BookmarkController#remove",
            "BookmarkController#save",
            "EligibilityController#acknowledge",
            "EligibilityController#detail",
            "EligibilityController#details",
            "EligibilityController#discoveries",
            "EligibilityController#progress",
            "EligibilityProfileController#catalog",
            "EligibilityProfileController#profile",
            "EligibilityProfileController#saveProfile",
            "NotificationController#count",
            "NotificationController#delete",
            "NotificationController#list",
            "NotificationController#read",
            "NotificationController#readAll",
            "NotificationPushDeviceController#current",
            "NotificationPushDeviceController#devices",
            "NotificationPushDeviceController#disable",
            "NotificationPushDeviceController#disableDevice",
            "NotificationPushDeviceController#register",
            "NotificationSubscriptionController#currentUser",
            "NotificationSubscriptionController#updateCurrentUser",
            "PrivacyController#chooseMember",
            "UserAuthenticationController#currentUser",
            "UserAuthenticationController#logout");

    @Autowired private MockMvc mvc;
    @Autowired @Qualifier("requestMappingHandlerMapping") private RequestMappingHandlerMapping mappings;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private UserRepository users;

    private final List<Call> calls = new ArrayList<>();

    /**
     * 로그인 없이 열린 쓰기 API(예: 본문 없는 비회원 분석 준비 POST)도 실제로 실행되므로 한 트랜잭션에서 부르고 되돌린다.
     * MockMvc는 같은 스레드에서 핸들러를 실행하므로 핸들러 트랜잭션이 여기에 합류한다. 로그인 없이 거절한 사용자 API는 회원으로
     * 한 번 더 불러, 역할 규칙 없이 기본 거부에 걸려 닫힌 것인지 가려낸다. 회원 요청은 핸들러까지 실행되어 SQL 오류가 트랜잭션을
     * 중단시킬 수 있으므로, 요청마다 회원을 저장하는 별도 트랜잭션에서 부르고 되돌린다(세션 필터가 회원을 DB에서 다시 확인한다).
     */
    @BeforeAll
    void callEveryApiWithoutLogin() {
        new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
            mappings.getHandlerMethods().forEach(this::callWithoutLogin);
            transaction.setRollbackOnly();
        });
        calls.replaceAll(call -> call.rejectedUserApi() ? call.withMemberStatus(statusAsMember(call)) : call);
    }

    @Test
    void 관리자_API는_로그인_없이_부르면_모두_거절한다() {
        List<String> open = calls.stream().filter(call -> call.path().contains(" /api/admin/") && !call.closed())
                .filter(call -> !call.path().equals("GET /api/admin/auth/csrf"))
                .map(Call::describe).toList();

        assertThat(calls).as("관리자 API를 찾지 못하면 검사가 비어 통과한다")
                .anyMatch(call -> call.path().contains(" /api/admin/"));
        assertThat(open).as("로그인 없이 열린 관리자 API").isEmpty();
    }

    @Test
    void 사용자_API는_정해진_것만_로그인_없이_거절하고_나머지는_열려_있다() {
        Set<String> closed = new TreeSet<>();
        Set<String> all = new TreeSet<>();
        calls.stream().filter(call -> !call.path().contains(" /api/admin/")).forEach(call -> {
            all.add(call.key());
            if (call.closed()) {
                closed.add(call.key());
            }
        });

        Set<String> expectedClosed = new TreeSet<>(CLOSED_USER_API);
        expectedClosed.addAll(DENIED_FOR_EVERYONE);
        assertThat(all).as("사용자 API를 찾지 못하면 검사가 비어 통과한다").containsAll(expectedClosed);
        assertThat(closed).as("로그인 없이 거절하는 사용자 API").containsExactlyInAnyOrderElementsOf(expectedClosed);
    }

    /** 회원 전용 목록에 이름만 올리고 역할 규칙을 빠뜨리면 기본 거부가 회원까지 막으므로 여기서 잡힌다. */
    @Test
    void 회원_전용_API는_회원으로_부르면_거절하지_않고_모두_거절_경로는_회원도_거절한다() {
        List<String> memberRejected = calls.stream().filter(call -> CLOSED_USER_API.contains(call.key()))
                .filter(call -> call.memberStatus() == null || call.memberStatus() == 401 || call.memberStatus() == 403)
                .map(Call::describe).toList();
        List<String> memberAllowed = calls.stream().filter(call -> DENIED_FOR_EVERYONE.contains(call.key()))
                .filter(call -> call.memberStatus() == null || call.memberStatus() != 403)
                .map(Call::describe).toList();

        assertThat(memberRejected).as("회원으로 불러도 거절하는 회원 전용 API").isEmpty();
        assertThat(memberAllowed).as("회원에게 열린 모두 거절 경로").isEmpty();
    }

    @Test
    void 로그인_사용자를_받는_API는_로그인_선택_목록이_아니면_로그인_없이_부를_때_거절한다() {
        List<String> open = calls.stream().filter(Call::takesLoginUser)
                .filter(call -> !OPTIONAL_LOGIN.containsKey(call.key()) && !call.closed())
                .map(Call::describe).toList();

        assertThat(open).as("로그인 없이 열린 로그인 사용자 API").isEmpty();
    }

    @Test
    void 로그인_선택_목록은_실제로_로그인_사용자를_받는_API만_가리킨다() {
        Set<String> takingLoginUser = new TreeSet<>();
        calls.stream().filter(Call::takesLoginUser).forEach(call -> takingLoginUser.add(call.key()));

        assertThat(takingLoginUser).containsAll(OPTIONAL_LOGIN.keySet());
    }

    @Test
    void 등록하지_않은_경로는_로그인_없이_부르면_로그인이_필요하다고_답한다() {
        assertThat(status(get("/api/v1/does-not-exist"))).isEqualTo(401);
        assertThat(status(post("/api/v1/does-not-exist").with(csrf()))).isEqualTo(401);
    }

    /** 세션 필터가 회원을 DB에서 다시 확인하므로 실제 회원을 저장해 부르고, 끝나면 되돌린다. */
    @Test
    void 등록하지_않은_경로는_회원이나_관리자로_로그인해도_거절한다() {
        new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
            User member = users.save(User.create("default-deny-member", LocalDateTime.now()));
            User admin = User.create("default-deny-admin", LocalDateTime.now());
            admin.grantAdmin();
            users.save(admin);
            String memberId = member.getId().toString();

            assertThat(status(get("/api/v1/does-not-exist").with(user(memberId).roles("USER")))).isEqualTo(403);
            assertThat(status(post("/api/v1/does-not-exist").with(user(memberId).roles("USER")).with(csrf())))
                    .isEqualTo(403);
            assertThat(status(get("/api/v1/does-not-exist").with(user(admin.getId().toString()).roles("USER", "ADMIN"))))
                    .isEqualTo(403);
            transaction.setRollbackOnly();
        });
    }

    /** 공개 경로는 HTTP 메서드까지 정해 연다. 같은 경로에 다른 메서드를 새로 받아도 저절로 열리지 않는다. */
    @Test
    void 공개_경로라도_허용하지_않은_메서드는_로그인_없이_거절한다() {
        assertThat(status(delete("/api/v1/regions").with(csrf()))).isEqualTo(401);
        assertThat(status(post("/api/v1/complexes/1").with(csrf()))).isEqualTo(401);
        assertThat(status(get("/api/v1/feedback"))).isEqualTo(401);
    }

    @Test
    void 공개_읽기_경로는_HEAD로_불러도_로그인_없이_열려_있다() {
        assertThat(status(head("/api/v1/seo/sitemaps/complexes.xml"))).isNotIn(401, 403);
        assertThat(status(head("/api/v1/regions").param("keyword", "seoul"))).isEqualTo(200);
    }

    /** 공개 경로는 실제 매핑 모양대로만 연다. 같은 접두어 아래 새 API를 만들어도 등록하지 않으면 열리지 않는다. */
    @Test
    void 공개_경로와_접두어가_같아도_등록하지_않은_경로는_로그인_없이_거절한다() {
        assertThat(status(get("/api/v1/seo/pages/internal/preview"))).isEqualTo(401);
        assertThat(status(get("/api/v1/seo/pages/complexes/1/preview"))).isEqualTo(401);
        assertThat(status(get("/api/v1/seo/sitemaps/private"))).isEqualTo(401);
        assertThat(status(get("/api/auth/oauth2/internal"))).isEqualTo(401);
        assertThat(status(get("/api/auth/oauth2/authorization/kakao/extra"))).isEqualTo(401);
        assertThat(status(get("/api/v1/complexes/"))).isEqualTo(401);
        assertThat(status(get("/api/v1/seo/pages/complexes/"))).isEqualTo(401);
        assertThat(status(get("/api/v1/seo/pages/regions/11/"))).isEqualTo(401);
        assertThat(status(post("/api/v1/announcements//views").with(csrf()))).isEqualTo(401);
    }

    /** springdoc 문서 경로는 GET과 HEAD 모두 열고, 꺼진 프로필에서는 찾을 수 없음으로 답한다. */
    @Test
    void API_문서_경로는_HEAD로_불러도_거절하지_않는다() {
        assertThat(status(head("/v3/api-docs.yaml"))).isEqualTo(404);
        assertThat(status(head("/v3/api-docs"))).isEqualTo(404);
    }

    /** API가 아닌 경로는 따로 열지 않는다. 기본 로그인 화면도 만들지 않으므로 거절된다. */
    @Test
    void API가_아닌_루트_파비콘_로그인_화면은_로그인_없이_거절한다() {
        assertThat(status(get("/"))).isEqualTo(401);
        assertThat(status(get("/favicon.ico"))).isEqualTo(401);
        assertThat(status(get("/login"))).isEqualTo(401);
    }

    private int status(MockHttpServletRequestBuilder request) {
        try {
            return mvc.perform(request).andReturn().getResponse().getStatus();
        } catch (Exception exception) {
            throw new IllegalStateException("요청을 보내지 못했습니다.", exception);
        }
    }

    private void callWithoutLogin(RequestMappingInfo mapping, HandlerMethod handler) {
        String key = handler.getBeanType().getSimpleName() + "#" + handler.getMethod().getName();
        for (String path : paths(mapping)) {
            for (HttpMethod method : methods(mapping)) {
                int status = status(request(method, path).with(csrf()));
                calls.add(new Call(key, method, path, status, null, takesLoginUser(handler)));
            }
        }
    }

    private int statusAsMember(Call call) {
        Integer status = new TransactionTemplate(transactionManager).execute(transaction -> {
            String memberId = users.save(User.create("security-sweep-member", LocalDateTime.now())).getId().toString();
            transaction.setRollbackOnly();
            return status(request(call.method(), call.uri()).with(user(memberId).roles("USER")).with(csrf()));
        });
        return Objects.requireNonNull(status);
    }

    private boolean takesLoginUser(HandlerMethod handler) {
        return Arrays.stream(handler.getMethodParameters()).anyMatch(parameter ->
                Authentication.class.isAssignableFrom(parameter.getParameterType())
                        || Principal.class.isAssignableFrom(parameter.getParameterType())
                        || parameter.hasParameterAnnotation(AuthenticationPrincipal.class)
                        || parameter.hasParameterAnnotation(LoginUser.class));
    }

    private static List<String> paths(RequestMappingInfo info) {
        return info.getPatternValues().stream().map(pattern -> pattern.replaceAll("\\{[^}]+}", "1")).toList();
    }

    private static List<HttpMethod> methods(RequestMappingInfo info) {
        Set<RequestMethod> declared = info.getMethodsCondition().getMethods();
        if (declared.isEmpty()) {
            return List.of(HttpMethod.GET);
        }
        return declared.stream().map(method -> HttpMethod.valueOf(method.name())).toList();
    }

    /** memberStatus는 로그인 없이 거절한 사용자 API만 회원으로 다시 부른 응답이고, 그 밖에는 null이다. */
    private record Call(String key, HttpMethod method, String uri, int status, Integer memberStatus, boolean takesLoginUser) {

        String path() {
            return method + " " + uri;
        }

        boolean rejectedUserApi() {
            return !uri.startsWith("/api/admin/") && closed();
        }

        Call withMemberStatus(int memberStatus) {
            return new Call(key, method, uri, status, memberStatus, takesLoginUser);
        }

        boolean closed() {
            return status == 401 || status == 403;
        }

        String describe() {
            return path() + " -> " + status + (memberStatus == null ? "" : ", 회원 " + memberStatus) + " (" + key + ")";
        }
    }
}
