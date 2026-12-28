package com.toadzip.backend.ingest.lh.result.repository;

import com.toadzip.backend.ingest.collection.repository.external.ExternalDataRequestException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 공공데이터포털에서 'LH 매입임대 당첨자 및 예비자 커트라인'(15179716) 파일을 받는다. 파일이 새로 올라오면 파일 ID가 바뀌므로 데이터 페이지에서
 * 지금 ID를 찾는다. 서비스 키는 필요 없다.
 */
@Component
public class LhRecruitmentResultClient {

    private static final String BASE_URL = "https://www.data.go.kr";
    private static final String DATA_ID = "15179716";
    private static final Pattern DETAIL_ID = Pattern.compile(
            "fn_fileDataDown\\('" + DATA_ID + "',\\s*'(uddi:[0-9a-f-]+)'");
    private static final Pattern FILE_ID = Pattern.compile("FILE_[0-9]+");
    private static final DateTimeFormatter DATA_DATE = DateTimeFormatter.ofPattern("MM/dd/yyyy");
    // 5,781행이 1.4 MB다. 매달 수백 행씩 는다.
    private static final int MAX_RESPONSE_BYTES = 16 * 1024 * 1024;

    private final RestClient client;
    private final ObjectMapper mapper;

    public LhRecruitmentResultClient(@Qualifier("lhRecruitmentResultRestClient") RestClient client,
            ObjectMapper mapper) {
        this.client = client;
        this.mapper = mapper;
    }

    /** 지금 올라와 있는 파일. 내용은 받지 않는다. */
    public PublishedFile findLatest() {
        Matcher detailId = DETAIL_ID.matcher(get("/data/" + DATA_ID + "/fileData.do"));
        if (!detailId.find()) {
            throw new ExternalDataRequestException("공공데이터포털에서 LH 모집 결과 파일을 찾지 못했습니다.");
        }
        return publishedFile(get("/tcs/dss/selectFileDataDownload.do?publicDataPk=" + DATA_ID + "&publicDataDetailPk="
                + detailId.group(1) + "&fileDetailSn=1"));
    }

    public String download(PublishedFile file) {
        return get("/cmm/cmm/fileDownload.do?atchFileId=" + file.id() + "&fileDetailSn=1");
    }

    private PublishedFile publishedFile(String body) {
        try {
            JsonNode information = mapper.readTree(body);
            String id = information.path("atchFileId").asString("");
            if (!FILE_ID.matcher(id).matches()) {
                throw new ExternalDataRequestException("LH 모집 결과 파일의 ID를 알 수 없습니다.");
            }
            return new PublishedFile(id, LocalDate.parse(
                    information.path("dataSetFileDetailInfo").path("stdrDe").asString(""), DATA_DATE));
        }
        catch (JacksonException | DateTimeParseException exception) {
            throw new ExternalDataRequestException("LH 모집 결과 파일 정보를 읽지 못했습니다.", exception);
        }
    }

    private String get(String path) {
        try {
            return client.get().uri(URI.create(BASE_URL + path))
                    .header("User-Agent", "Mozilla/5.0 (compatible; Toadzip/1.0)")
                    .exchange((request, response) -> {
                        requireOk(response.getStatusCode().value());
                        byte[] bytes = response.getBody().readNBytes(MAX_RESPONSE_BYTES + 1);
                        if (bytes.length == 0 || bytes.length > MAX_RESPONSE_BYTES) {
                            throw new ExternalDataRequestException("LH 모집 결과 응답이 비어 있거나 16 MiB를 초과합니다.");
                        }
                        return new String(bytes, StandardCharsets.UTF_8);
                    });
        }
        catch (ResourceAccessException exception) {
            throw ExternalDataRequestException.retryable("공공데이터포털에 연결하거나 응답을 읽지 못했습니다.", exception);
        }
    }

    private static void requireOk(int status) {
        if (status == 429) {
            throw ExternalDataRequestException.rateLimited("공공데이터포털 요청이 호출 제한(429)에 도달했습니다.");
        }
        if (status >= 500) {
            throw ExternalDataRequestException.retryable("공공데이터포털 서버 오류: HTTP " + status);
        }
        if (status != 200) {
            throw new ExternalDataRequestException("공공데이터포털 요청 실패: HTTP " + status);
        }
    }

    /** @param dataDate 자료 기준일. 이 날짜가 같으면 내용도 같다고 본다 */
    public record PublishedFile(String id, LocalDate dataDate) {
    }
}
