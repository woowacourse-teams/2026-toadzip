package com.toadzip.backend.global.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

/**
 * 기본값 거부가 API 밖의 경로까지 막지 않는지 실제 서버로 확인한다. 관리 포트도 같은 보안 설정을 거치므로, 여기가 막히면 배포
 * 헬스체크와 메트릭 수집이 실패한다. 오류 전달은 서블릿 컨테이너가 하므로 MockMvc로는 확인할 수 없다.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        // 소셜 로그인을 끈 운영 기본값으로 기동하는 경로를 이 컨텍스트가 지킨다. 다른 통합 테스트는 켠 채로 뜬다.
        properties = {"spring.main.web-application-type=servlet", "app.user.oauth.enabled=false"}
)
@ActiveProfiles("test")
class OperationalEndpointSecurityTest {

    private static final HttpClient HTTP_CLIENT = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @LocalManagementPort
    private int managementPort;

    @Test
    void 관리_포트의_헬스체크와_메트릭은_로그인_없이_답한다() throws Exception {
        assertThat(get(managementPort, "/actuator/health", "*/*").statusCode()).isEqualTo(200);
        assertThat(get(managementPort, "/actuator/prometheus", "*/*").statusCode()).isEqualTo(200);
    }

    /** 관리 포트에서도 등록하지 않은 actuator 응답(엔드포인트 목록)은 닫는다. */
    @Test
    void 관리_포트의_다른_actuator_경로는_로그인_없이_거절한다() throws Exception {
        assertThat(get(managementPort, "/actuator", "*/*").statusCode()).isEqualTo(401);
    }

    /** 관리 포트를 따로 쓰므로 메인 포트에는 actuator가 없다. */
    @Test
    void 메인_포트는_actuator를_제공하지_않는다() throws Exception {
        assertThat(get(port, "/actuator/health", "*/*").statusCode()).isEqualTo(404);
        assertThat(get(port, "/actuator/prometheus", "*/*").statusCode()).isEqualTo(404);
    }

    @Test
    void 허용한_요청이_실패하면_오류_전달에서_막지_않고_원래_상태로_답한다() throws Exception {
        HttpResponse<String> response = get(port, "/api/v1/regions?keyword=seoul", "image/png");

        assertThat(response.statusCode()).isEqualTo(406);
    }

    @Test
    void 오류_화면_경로를_직접_부르면_거절한다() throws Exception {
        assertThat(get(port, "/error", "*/*").statusCode()).isEqualTo(401);
    }

    private static HttpResponse<String> get(int port, String path, String accept) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Accept", accept)
                .GET()
                .build();
        return HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
