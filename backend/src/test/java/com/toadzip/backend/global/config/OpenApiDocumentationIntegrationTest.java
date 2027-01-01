package com.toadzip.backend.global.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.jayway.jsonpath.JsonPath;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.main.web-application-type=servlet"
)
@ActiveProfiles({"local", "test"})
class OpenApiDocumentationIntegrationTest {

    private static final Set<String> COMMON_SEARCH_PARAMETERS = Set.of(
            "keyword",
            "regionCode",
            "rentalTypes",
            "applicationStatuses",
            "agencyCodes",
            "recruitmentTypes",
            "minDeposit",
            "maxDeposit",
            "minMonthlyRent",
            "maxMonthlyRent",
            "minExclusiveArea",
            "maxExclusiveArea",
            "builtYearFrom",
            "builtYearTo",
            "hasElevator",
            "hasActiveAnnouncement",
            "southWestLat",
            "southWestLng",
            "northEastLat",
            "northEastLng"
    );

    private static final Set<String> LIST_ONLY_PARAMETERS = Set.of("sort", "cursor", "size");

    private static final Set<String> V2_MAP_ONLY_PARAMETERS =
            Set.of("zoom", "previousResolvedStage", "clusteringProfile");

    @LocalServerPort
    private int port;

    @Test
    void 거리뷰_경로_입력_enum_오류와_응답을_명세한다() throws Exception {
        HttpResponse<String> response = TestHttpClient.get(port, "/v3/api-docs");
        assertEquals(200, response.statusCode());
        JsonNode document = JsonMapper.builder().build().readTree(response.body());
        JsonNode paths = document.path("paths");
        JsonNode publicGet = paths.path("/api/v1/complexes/{complexId}/street-view").path("get");
        assertThat(publicGet.path("responses").has("200")).isTrue();
        assertThat(publicGet.path("responses").has("404")).isTrue();
        assertThat(publicGet.path("responses").has("503")).isTrue();
        JsonNode policy = paths.path("/api/admin/street-view-policy");
        assertThat(policy.has("get")).isTrue();
        assertThat(policy.path("put").path("responses").has("409")).isTrue();
        assertThat(paths.path("/api/admin/street-view-policy/changes").has("get")).isTrue();
        JsonNode event = paths.path("/api/v1/street-view/events").path("post");
        for (String code : List.of("204", "400", "403", "404", "409", "413", "415", "429", "503")) {
            assertThat(event.path("responses").has(code)).as(code).isTrue();
        }
        assertThat(event.path("responses").path("204").has("content")).isFalse();
        assertThat(event.path("responses").path("413").path("content").path("application/json").path("schema")
                .path("$ref").asText()).endsWith("/ErrorResponse");
        JsonNode schema = document.path("components").path("schemas").path("StreetViewEventRequest");
        assertThat(StreamSupport.stream(schema.path("required").spliterator(), false).map(JsonNode::asText).toList())
                .contains("attemptId", "complexId", "policyRevision", "type", "phase", "durationMs");
        assertThat(StreamSupport.stream(schema.path("properties").path("type").path("enum").spliterator(), false)
                .map(JsonNode::asText).toList()).containsExactly("STARTED", "READY", "FAILED", "CANCELLED");
        assertThat(schema.path("properties").path("durationMs").path("maximum").asLong()).isEqualTo(600000);
    }

    @Test
    void 로컬_프로필은_헬스_체크_API가_포함된_OpenAPI_문서를_제공한다() throws Exception {
        HttpResponse<String> response = TestHttpClient.get(port, "/v3/api-docs");

        assertEquals(200, response.statusCode());
        assertTrue(response.headers().firstValue("content-type").orElseThrow().startsWith("application/json"));
        assertNotNull(JsonPath.read(response.body(), "$.paths['/api/health'].get"));
    }

    @Test
    void 로컬_프로필은_YAML_OpenAPI_문서를_제공한다() throws Exception {
        HttpResponse<String> response = TestHttpClient.get(port, "/v3/api-docs.yaml");

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("/api/health"));
        assertEquals(200, TestHttpClient.head(port, "/v3/api-docs.yaml"));
    }

    @Test
    void 로컬_프로필은_Swagger_UI를_제공한다() throws Exception {
        HttpResponse<String> response = TestHttpClient.get(port, "/swagger-ui/index.html");

        assertEquals(200, response.statusCode());
        assertTrue(response.headers().firstValue("content-type").orElseThrow().startsWith("text/html"));
    }

    @Test
    void OpenAPI_문서는_서비스_기본_정보를_제공한다() throws Exception {
        HttpResponse<String> response = TestHttpClient.get(port, "/v3/api-docs");

        assertEquals(200, response.statusCode());
        assertEquals("공공주택 복덕방 API", JsonPath.read(response.body(), "$.info.title"));
        assertEquals("0.0.1", JsonPath.read(response.body(), "$.info.version"));
    }

    @Test
    void 로컬_프로필_OpenAPI는_단지_목록_지도_상세_GET_경로를_제공한다() throws Exception {
        HttpResponse<String> response = TestHttpClient.get(port, "/v3/api-docs");

        assertEquals(200, response.statusCode());
        assertAll(
                () -> assertNotNull(JsonPath.read(response.body(), "$.paths['/api/v1/complexes'].get")),
                () -> assertFalse(JsonPath.<Map<String, Object>>read(response.body(), "$.paths")
                        .containsKey("/api/v1/complexes/map")),
                () -> assertNotNull(JsonPath.read(response.body(), "$.paths['/api/v2/complexes/map'].get")),
                () -> assertNotNull(JsonPath.read(
                        response.body(),
                        "$.paths['/api/v1/complexes/{complexId}'].get"
                ))
        );
    }

    @Test
    void 단지_OpenAPI는_지도_경계를_지도에만_필수_query_parameter로_제공한다() throws Exception {
        HttpResponse<String> response = TestHttpClient.get(port, "/v3/api-docs");

        assertEquals(200, response.statusCode());
        assertAll(
                () -> assertOptionalQueryParameter(response.body(), "/api/v1/complexes", "southWestLat"),
                () -> assertOptionalQueryParameter(response.body(), "/api/v1/complexes", "southWestLng"),
                () -> assertOptionalQueryParameter(response.body(), "/api/v1/complexes", "northEastLat"),
                () -> assertOptionalQueryParameter(response.body(), "/api/v1/complexes", "northEastLng"),
                () -> assertRequiredQueryParameter(response.body(), "/api/v2/complexes/map", "southWestLat"),
                () -> assertRequiredQueryParameter(response.body(), "/api/v2/complexes/map", "southWestLng"),
                () -> assertRequiredQueryParameter(response.body(), "/api/v2/complexes/map", "northEastLat"),
                () -> assertRequiredQueryParameter(response.body(), "/api/v2/complexes/map", "northEastLng")
        );
    }

    @Test
    void 지역_검색_OpenAPI는_keyword_필수_query_parameter와_최대_길이를_제공한다() throws Exception {
        HttpResponse<String> response = TestHttpClient.get(port, "/v3/api-docs");

        assertEquals(200, response.statusCode());
        assertNotNull(JsonPath.read(response.body(), "$.paths['/api/v1/regions'].get"));
        assertRequiredQueryParameter(response.body(), "/api/v1/regions", "keyword");
        assertEquals(
                List.of(50),
                JsonPath.read(
                        response.body(),
                        "$.paths['/api/v1/regions'].get.parameters[?(@.name == 'keyword' && @.in == 'query')]"
                                + ".schema.maxLength"
                )
        );
    }

    @Test
    void 단지_목록과_지도_OpenAPI는_모든_공통_검색_parameter를_제공한다() throws Exception {
        HttpResponse<String> response = TestHttpClient.get(port, "/v3/api-docs");

        assertEquals(200, response.statusCode());
        Set<String> expectedListParameters = new HashSet<>(COMMON_SEARCH_PARAMETERS);
        expectedListParameters.addAll(LIST_ONLY_PARAMETERS);
        List<Map<String, Object>> listParameters = parameters(response.body(), "/api/v1/complexes");
        Set<String> expectedV2MapParameters = new HashSet<>(COMMON_SEARCH_PARAMETERS);
        expectedV2MapParameters.addAll(V2_MAP_ONLY_PARAMETERS);
        List<Map<String, Object>> v2MapParameters = parameters(response.body(), "/api/v2/complexes/map");
        assertAll(
                () -> assertExactQueryParameters(listParameters, expectedListParameters),
                () -> assertExactQueryParameters(v2MapParameters, expectedV2MapParameters),
                () -> assertOptionalQueryParameter(response.body(), "/api/v2/complexes/map", "clusteringProfile")
        );
    }

    @Test
    void v2_지도_OpenAPI는_zoom과_node_판별_계약을_제공한다() throws Exception {
        HttpResponse<String> response = TestHttpClient.get(port, "/v3/api-docs");

        assertEquals(200, response.statusCode());
        assertRequiredQueryParameter(response.body(), "/api/v2/complexes/map", "zoom");
        assertOptionalQueryParameter(response.body(), "/api/v2/complexes/map", "previousResolvedStage");
        assertMapNodeDiscriminator(response.body());
    }

    @Test
    void 단지_목록_OpenAPI만_정렬과_cursor_size_계약을_제공한다() throws Exception {
        HttpResponse<String> response = TestHttpClient.get(port, "/v3/api-docs");

        assertEquals(200, response.statusCode());
        Map<String, Object> sort = queryParameter(response.body(), "/api/v1/complexes", "sort");
        Map<String, Object> size = queryParameter(response.body(), "/api/v1/complexes", "size");
        Map<String, Object> sortSchema = schema(sort);
        Map<String, Object> sizeSchema = schema(size);
        assertAll(
                () -> assertEquals(List.of(
                        "RECRUITING_FIRST",
                        "LATEST_ANNOUNCEMENT",
                        "DEPOSIT_ASC",
                        "MONTHLY_RENT_ASC",
                        "AREA_DESC",
                        "COMPLETION_DATE_DESC"
                ), sortSchema.get("enum")),
                () -> assertEquals("RECRUITING_FIRST", sortSchema.get("default")),
                () -> assertEquals(20, sizeSchema.get("default")),
                () -> assertTrue(queryParameterNames(response.body(), "/api/v1/complexes")
                        .containsAll(LIST_ONLY_PARAMETERS)),
                () -> assertTrue(queryParameterNames(response.body(), "/api/v2/complexes/map")
                        .stream()
                        .noneMatch(LIST_ONLY_PARAMETERS::contains))
        );
    }

    private void assertRequiredQueryParameter(String document, String path, String parameterName) {
        List<Boolean> requiredValues = JsonPath.read(
                document,
                "$.paths['" + path + "'].get.parameters[?(@.name == '" + parameterName
                        + "' && @.in == 'query')].required"
        );
        assertEquals(List.of(true), requiredValues);
    }

    private void assertOptionalQueryParameter(String document, String path, String parameterName) {
        Map<String, Object> parameter = queryParameter(document, path, parameterName);
        assertEquals(false, parameter.get("required"));
    }

    private void assertMapNodeDiscriminator(String document) {
        String schemaPath = "$.components.schemas.HousingMapNodeResponse";
        List<String> variants = JsonPath.read(document, schemaPath + ".oneOf[*]['$ref']");
        Map<String, String> mapping = JsonPath.read(document, schemaPath + ".discriminator.mapping");
        assertEquals(Set.of(
                "#/components/schemas/HousingMapAggregateNodeResponse",
                "#/components/schemas/HousingMapIndividualNodeResponse"
        ), Set.copyOf(variants));
        assertEquals("type", JsonPath.read(document, schemaPath + ".discriminator.propertyName"));
        assertEquals(Map.of(
                "AGGREGATE", "#/components/schemas/HousingMapAggregateNodeResponse",
                "INDIVIDUAL", "#/components/schemas/HousingMapIndividualNodeResponse"
        ), mapping);
        assertEquals(List.of("AGGREGATE"), mapNodeTypeValues(document, "HousingMapAggregateNodeResponse"));
        assertEquals(List.of("INDIVIDUAL"), mapNodeTypeValues(document, "HousingMapIndividualNodeResponse"));
    }

    private List<String> mapNodeTypeValues(String document, String schemaName) {
        String schemaPath = "$.components.schemas." + schemaName;
        return JsonPath.read(document, schemaPath + ".properties.type.enum");
    }

    private List<Map<String, Object>> parameters(String document, String path) {
        return JsonPath.read(document, "$.paths['" + path + "'].get.parameters");
    }

    private Set<String> queryParameterNames(String document, String path) {
        return parameterNames(parameters(document, path));
    }

    private void assertExactQueryParameters(
            List<Map<String, Object>> parameters,
            Set<String> expectedNames
    ) {
        List<String> names = new ArrayList<>();
        parameters.forEach(parameter -> {
            assertEquals("query", parameter.get("in"));
            names.add((String) parameter.get("name"));
        });
        assertEquals(expectedNames.size(), parameters.size());
        assertEquals(names.size(), Set.copyOf(names).size());
        assertEquals(expectedNames, Set.copyOf(names));
    }

    private Set<String> parameterNames(List<Map<String, Object>> parameters) {
        return parameters.stream()
                .map(parameter -> (String) parameter.get("name"))
                .collect(Collectors.toUnmodifiableSet());
    }

    private Map<String, Object> queryParameter(String document, String path, String parameterName) {
        List<Map<String, Object>> matchingParameters = parameters(document, path).stream()
                .filter(parameter -> parameterName.equals(parameter.get("name")))
                .toList();
        assertEquals(1, matchingParameters.size());
        Map<String, Object> parameter = matchingParameters.getFirst();
        assertEquals("query", parameter.get("in"));
        return parameter;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> schema(Map<String, Object> parameter) {
        return (Map<String, Object>) parameter.get("schema");
    }
}
