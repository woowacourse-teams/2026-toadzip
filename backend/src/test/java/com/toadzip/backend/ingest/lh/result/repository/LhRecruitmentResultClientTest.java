package com.toadzip.backend.ingest.lh.result.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.toadzip.backend.ingest.collection.repository.external.ExternalDataRequestException;
import com.toadzip.backend.ingest.lh.result.repository.LhRecruitmentResultClient.PublishedFile;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

class LhRecruitmentResultClientTest {

    private static final String PAGE = "https://www.data.go.kr/data/15179716/fileData.do";
    private static final String INFORMATION = "https://www.data.go.kr/tcs/dss/selectFileDataDownload.do"
            + "?publicDataPk=15179716&publicDataDetailPk=uddi:ba483695-c517-4652-bc27-f71537bf8f2f&fileDetailSn=1";
    private static final String PAGE_HTML = "<button onclick=\"fileDetailObj.fn_fileDataDown('15179716', "
            + "'uddi:ba483695-c517-4652-bc27-f71537bf8f2f', '','1', '1')\">다운로드</button>";

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final LhRecruitmentResultClient client =
            new LhRecruitmentResultClient(builder.build(), JsonMapper.builder().build());

    @Test
    void 데이터_페이지에서_지금_올라온_파일과_기준일을_찾아_받는다() {
        server.expect(requestTo(PAGE)).andRespond(withSuccess(PAGE_HTML, MediaType.TEXT_HTML));
        server.expect(requestTo(INFORMATION)).andRespond(withSuccess("""
                {"atchFileId":"FILE_000000007790566","dataSetFileDetailInfo":{"stdrDe":"11/10/2026"}}
                """, MediaType.TEXT_HTML));
        server.expect(requestTo("https://www.data.go.kr/cmm/cmm/fileDownload.do"
                + "?atchFileId=FILE_000000007790566&fileDetailSn=1"))
                .andRespond(withSuccess("지역본부", MediaType.APPLICATION_OCTET_STREAM));

        PublishedFile latest = client.findLatest();

        assertThat(latest).isEqualTo(new PublishedFile("FILE_000000007790566", LocalDate.of(2026, 11, 10)));
        assertThat(client.download(latest)).isEqualTo("지역본부");
        server.verify();
    }

    @Test
    void 데이터_페이지에_파일이_없으면_받지_않는다() {
        server.expect(requestTo(PAGE)).andRespond(withSuccess("<html>점검 중</html>", MediaType.TEXT_HTML));

        assertThatThrownBy(client::findLatest).isInstanceOf(ExternalDataRequestException.class);
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "<html>오류</html>",
            "{\"atchFileId\":\"../../etc\",\"dataSetFileDetailInfo\":{\"stdrDe\":\"11/10/2026\"}}",
            "{\"atchFileId\":\"FILE_1\",\"dataSetFileDetailInfo\":{\"stdrDe\":\"\"}}",
    })
    void 파일_ID나_기준일을_읽지_못하면_받지_않는다(String information) {
        server.expect(requestTo(PAGE)).andRespond(withSuccess(PAGE_HTML, MediaType.TEXT_HTML));
        server.expect(requestTo(INFORMATION)).andRespond(withSuccess(information, MediaType.TEXT_HTML));

        assertThatThrownBy(client::findLatest).isInstanceOf(ExternalDataRequestException.class);
    }
}
