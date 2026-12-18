package com.toadzip.backend.global.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import java.security.Principal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * 로그인 없이 부른 요청을 API마다 거절하는지(401·403) 받는지 고정한다. 보안 설정이나 로그인 사용자 주입을 바꿔도 닫힌 API는 닫히고
 * 열린 API는 열려 있어야 한다. 보안 설정은 지금 등록하지 않은 경로를 열어 두므로(`anyRequest().permitAll()`), 로그인 사용자를 받는
 * 새 API를 경로 규칙에 등록하지 않으면 여기서 잡힌다. 기본값을 거부로 바꾸면 없는 경로의 응답이 바뀌므로 그 기록 테스트의 기대값도
 * 함께 고친다.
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

    /** 관리자 API(/api/admin)가 아니면서 로그인 없이 부르면 거절하는 API 전부. 이 밖의 사용자 API는 로그인 없이 열려 있어야 한다. */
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

    private final List<Call> calls = new ArrayList<>();

    /**
     * 로그인 없이 열린 쓰기 API(예: 본문 없는 비회원 분석 준비 POST)도 실제로 실행되므로 한 트랜잭션에서 부르고 되돌린다.
     * MockMvc는 같은 스레드에서 핸들러를 실행하므로 핸들러 트랜잭션이 여기에 합류한다.
     */
    @BeforeAll
    void callEveryApiWithoutLogin() {
        new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
            mappings.getHandlerMethods().forEach(this::callWithoutLogin);
            transaction.setRollbackOnly();
        });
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

        assertThat(all).as("사용자 API를 찾지 못하면 검사가 비어 통과한다").containsAll(CLOSED_USER_API);
        assertThat(closed).as("로그인 없이 거절하는 사용자 API").containsExactlyInAnyOrderElementsOf(CLOSED_USER_API);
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

    /**
     * 현재 기본값(`anyRequest().permitAll()`)의 기록이다. 등록하지 않은 경로를 거부로 바꾸면 401이 되므로, 그 변경에서 기대값을
     * 401로 고친다.
     */
    @Test
    void 기본값이_허용인_지금은_없는_경로를_로그인_없이_부르면_찾을_수_없음으로_답한다() throws Exception {
        int status = mvc.perform(get("/api/v1/does-not-exist")).andReturn().getResponse().getStatus();

        assertThat(status).isEqualTo(404);
    }

    private void callWithoutLogin(RequestMappingInfo mapping, HandlerMethod handler) {
        String key = handler.getBeanType().getSimpleName() + "#" + handler.getMethod().getName();
        for (String path : paths(mapping)) {
            for (HttpMethod method : methods(mapping)) {
                int status = statusWithoutLogin(method, path);
                calls.add(new Call(key, method + " " + path, status, takesLoginUser(handler)));
            }
        }
    }

    private int statusWithoutLogin(HttpMethod method, String path) {
        try {
            return mvc.perform(request(method, path).with(csrf())).andReturn().getResponse().getStatus();
        } catch (Exception exception) {
            throw new IllegalStateException(method + " " + path + " 요청을 보내지 못했습니다.", exception);
        }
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

    private record Call(String key, String path, int status, boolean takesLoginUser) {

        boolean closed() {
            return status == 401 || status == 403;
        }

        String describe() {
            return path + " -> " + status + " (" + key + ")";
        }
    }
}
