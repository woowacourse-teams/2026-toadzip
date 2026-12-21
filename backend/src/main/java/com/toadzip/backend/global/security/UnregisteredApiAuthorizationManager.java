package com.toadzip.backend.global.security;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.springframework.http.HttpMethod;
import org.springframework.http.server.PathContainer;
import org.springframework.http.server.RequestPath;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.web.HttpMediaTypeException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.UnsatisfiedServletRequestParameterException;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.web.util.ServletRequestPathUtils;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

/**
 * 역할 규칙에 걸리지 않은 요청의 마지막 판정이다. 요청을 받을 컨트롤러 매핑을 MVC와 같은 방법으로 찾아 판정한다.
 * <ul>
 *     <li>받는 컨트롤러가 없으면 통과시켜 MVC가 찾을 수 없음(404)으로 답하게 한다.</li>
 *     <li>MVC가 고른 매핑 패턴과 HTTP 메서드가 공개 API 목록에 있으면 로그인 없이 통과시킨다. 경로 문자열이 아니라 고른 매핑으로
 *     보므로, 공개 경로 변수와 겹치는 새 고정 경로(예: 공고 상세 옆의 새 목록 API)는 공개되지 않는다.</li>
 *     <li>그 밖의 컨트롤러 요청은 등록을 빠뜨린 API로 보고 로그인 여부와 상관없이 거절한다(비로그인 401, 로그인 403).</li>
 *     <li>MVC가 매핑을 고르지 못한 요청(메서드·형식·필수 값 불일치 예외, 일반 OPTIONS의 Allow 응답)은 어떤 핸들러도 실행하지
 *     않는다. 이때는 요청 경로가 공개 패턴에 맞으면 통과시켜 MVC가 원래 응답(405·406·415·400, OPTIONS 200)으로 답하게 하고,
 *     아니면 거절한다. 메서드 불일치와 OPTIONS는 그 경로가 어느 메서드로든 공개돼 있으면 되고, 형식·필수 값 불일치는 요청 메서드의
 *     공개 패턴에 맞아야 한다. 그 밖의 예외는 거절한다.</li>
 * </ul>
 * HEAD는 MVC가 GET 매핑으로 받으므로 공개 GET 목록으로 판정한다.
 */
public final class UnregisteredApiAuthorizationManager implements AuthorizationManager<RequestAuthorizationContext> {

    private final Supplier<RequestMappingHandlerMapping> mappings;
    private final Set<String> publicGetPatterns;
    private final Set<String> publicPostPatterns;
    private final List<PathPattern> parsedGetPatterns;
    private final List<PathPattern> parsedPostPatterns;
    private final List<PathPattern> allPublicPatterns;

    public UnregisteredApiAuthorizationManager(
            Supplier<RequestMappingHandlerMapping> mappings,
            Set<String> publicGetPatterns,
            Set<String> publicPostPatterns
    ) {
        this.mappings = mappings;
        this.publicGetPatterns = Set.copyOf(publicGetPatterns);
        this.publicPostPatterns = Set.copyOf(publicPostPatterns);
        this.parsedGetPatterns = parse(publicGetPatterns);
        this.parsedPostPatterns = parse(publicPostPatterns);
        this.allPublicPatterns = Stream.concat(parsedGetPatterns.stream(), parsedPostPatterns.stream()).toList();
    }

    @Override
    public AuthorizationResult authorize(
            Supplier<? extends Authentication> authentication,
            RequestAuthorizationContext context
    ) {
        return new AuthorizationDecision(allows(context.getRequest()));
    }

    private boolean allows(HttpServletRequest request) {
        RequestPath previous = ServletRequestPathUtils.hasParsedRequestPath(request)
                ? ServletRequestPathUtils.getParsedRequestPath(request)
                : null;
        ServletRequestPathUtils.parseAndCache(request);
        try {
            if (mappings.get().getHandler(request) == null) {
                return true;
            }
            Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
            if (pattern == null && HttpMethod.OPTIONS.matches(request.getMethod())) {
                return matchesPublicPath(request, allPublicPatterns);
            }
            return isPublic(request.getMethod(), pattern);
        } catch (HttpRequestMethodNotSupportedException methodNotChosen) {
            return matchesPublicPath(request, allPublicPatterns);
        } catch (HttpMediaTypeException | UnsatisfiedServletRequestParameterException formatNotChosen) {
            return matchesPublicPath(request, publicPatternsFor(request.getMethod()));
        } catch (Exception unexpected) {
            return false;
        } finally {
            if (previous == null) {
                ServletRequestPathUtils.clearParsedRequestPath(request);
            } else {
                ServletRequestPathUtils.setParsedRequestPath(previous, request);
            }
        }
    }

    private boolean isPublic(String method, Object pattern) {
        if (!(pattern instanceof String matched)) {
            return false;
        }
        if (HttpMethod.GET.matches(method) || HttpMethod.HEAD.matches(method)) {
            return publicGetPatterns.contains(matched);
        }
        return HttpMethod.POST.matches(method) && publicPostPatterns.contains(matched);
    }

    private List<PathPattern> publicPatternsFor(String method) {
        if (HttpMethod.GET.matches(method) || HttpMethod.HEAD.matches(method)) {
            return parsedGetPatterns;
        }
        return HttpMethod.POST.matches(method) ? parsedPostPatterns : List.of();
    }

    private static boolean matchesPublicPath(HttpServletRequest request, List<PathPattern> patterns) {
        PathContainer path = ServletRequestPathUtils.getParsedRequestPath(request).pathWithinApplication();
        return patterns.stream().anyMatch(pattern -> pattern.matches(path));
    }

    private static List<PathPattern> parse(Set<String> patterns) {
        return patterns.stream().map(PathPatternParser.defaultInstance::parse).toList();
    }
}
