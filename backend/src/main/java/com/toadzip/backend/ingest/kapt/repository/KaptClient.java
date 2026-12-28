package com.toadzip.backend.ingest.kapt.repository;

import com.toadzip.backend.ingest.collection.configuration.ExternalDataIngestProperties;
import com.toadzip.backend.ingest.collection.repository.external.DataGoKrOpenApiClient;
import com.toadzip.backend.ingest.collection.repository.external.ExternalDataRequestException;
import com.toadzip.backend.ingest.collection.repository.external.ExternalResponseRows;
import com.toadzip.backend.ingest.kapt.domain.KaptBasicInfo;
import com.toadzip.backend.ingest.kapt.domain.KaptFeeItem;
import com.toadzip.backend.ingest.kapt.domain.KaptListing;
import com.toadzip.backend.ingest.kapt.domain.KaptListingPage;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** K-apt(공동주택관리정보시스템)가 공공데이터포털에 여는 단지 목록·기본정보·관리비 API를 부른다. */
@Component
@EnableConfigurationProperties(KaptProperties.class)
public class KaptClient {

    private static final String SUCCESS = "00";
    private static final String DAILY_LIMIT = "22";
    private static final String BODY = "/response/body";
    private static final int LISTING_PAGE_SIZE = 1_000;
    private static final Set<String> NOT_AMOUNTS = Set.of("kaptCode", "kaptName");
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyyMM");

    private final DataGoKrOpenApiClient api;

    public KaptClient(@Qualifier("externalDataRestClient") RestClient client, ObjectMapper mapper,
            ExternalDataIngestProperties ingest, KaptProperties properties) {
        api = new DataGoKrOpenApiClient(client, mapper, properties.baseUrl(), ingest.serviceKey(), "K-apt",
                KaptClient::requireSuccess);
    }

    /** @param page 1부터 시작하는 페이지 번호 */
    public KaptListingPage fetchListings(int page) {
        MultiValueMap<String, String> params = params();
        params.add("pageNo", String.valueOf(page));
        params.add("numOfRows", String.valueOf(LISTING_PAGE_SIZE));
        JsonNode body = api.get("AptListService4/getTotalAptList4", params).at(BODY);
        return new KaptListingPage(exact(body.path("totalCount"), BigDecimal::intValueExact),
                listingRows(body.path("items")).stream().map(KaptClient::listing).toList());
    }

    public KaptBasicInfo fetchBasicInfo(String kaptCode) {
        MultiValueMap<String, String> params = params();
        params.add("kaptCode", kaptCode);
        JsonNode item = item(api.get("AptBasisInfoServiceV6/getAphusBassInfoV6", params));
        return new KaptBasicInfo(text(item.path("doroJuso")), exact(item.path("hoCnt"), BigDecimal::intValueExact),
                number(item.path("privArea")));
    }

    /** @return 세부 이름마다 단지 전체 금액(원). 올리지 않은 금액은 0원으로 온다. */
    public Map<String, Long> fetchFee(String kaptCode, YearMonth month, KaptFeeItem feeItem) {
        MultiValueMap<String, String> params = params();
        params.add("kaptCode", kaptCode);
        params.add("searchDate", month.format(MONTH));
        JsonNode item = item(api.get(feeItem.path(), params));
        Map<String, Long> amounts = new LinkedHashMap<>();
        for (Map.Entry<String, JsonNode> property : item.properties()) {
            if (!NOT_AMOUNTS.contains(property.getKey())) {
                amounts.put(property.getKey(), exact(property.getValue(), BigDecimal::longValueExact));
            }
        }
        if (amounts.isEmpty()) {
            throw new ExternalDataRequestException("K-apt 관리비 응답에 금액이 없습니다.");
        }
        return amounts;
    }

    private static MultiValueMap<String, String> params() {
        MultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("_type", "json");
        return params;
    }

    private static void requireSuccess(JsonNode root) {
        JsonNode header = root.path("response").path("header");
        String code = header.path("resultCode").asString("");
        if (SUCCESS.equals(code)) {
            return;
        }
        String message = "K-apt 원천 오류 resultCode=" + code + ", " + header.path("resultMsg").asString("");
        if (DAILY_LIMIT.equals(code)) {
            throw ExternalDataRequestException.rateLimited(message);
        }
        throw new ExternalDataRequestException(message);
    }

    /** 공공데이터포털의 목록은 API에 따라 {@code items}가 바로 배열이거나 그 안의 {@code item}이 배열이다. */
    private static List<JsonNode> listingRows(JsonNode items) {
        if (items.has("item")) {
            return ExternalResponseRows.at(items, "/item");
        }
        if (items.isArray()) {
            return ExternalResponseRows.at(items, "");
        }
        return List.of();
    }

    private static KaptListing listing(JsonNode row) {
        String kaptCode = text(row.path("kaptCode"));
        if (kaptCode.isEmpty()) {
            throw new ExternalDataRequestException("K-apt 단지 목록에 단지 코드가 없는 행이 있습니다.");
        }
        return new KaptListing(kaptCode, text(row.path("kaptName")), text(row.path("bjdCode")));
    }

    private static JsonNode item(JsonNode root) {
        JsonNode item = root.at(BODY + "/item");
        if (!item.isObject()) {
            throw new ExternalDataRequestException("K-apt 응답에 단지 값이 없습니다.");
        }
        return item;
    }

    private static String text(JsonNode value) {
        return value.asString("").strip();
    }

    /** 정수여야 하는 값. 소수이거나 너무 크면 그 단지만 실패로 남기고 다음 단지로 넘어가게 요청 실패로 알린다. */
    private static <T> T exact(JsonNode value, Function<BigDecimal, T> toWhole) {
        try {
            return toWhole.apply(number(value));
        }
        catch (ArithmeticException exception) {
            throw new ExternalDataRequestException("K-apt 응답의 숫자가 정수가 아닙니다: " + text(value));
        }
    }

    /** 숫자를 수로 주는 API와 문자열로 주는 API가 섞여 있다. 비어 있으면 0이다. */
    private static BigDecimal number(JsonNode value) {
        String text = text(value);
        if (text.isEmpty()) {
            return BigDecimal.ZERO;
        }
        try {
            return new BigDecimal(text);
        }
        catch (NumberFormatException exception) {
            throw new ExternalDataRequestException("K-apt 응답의 숫자를 읽지 못했습니다: " + text);
        }
    }
}
