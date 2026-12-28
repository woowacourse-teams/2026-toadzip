package com.toadzip.backend.ingest.lh.result;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.toadzip.backend.global.config.IntegrationTest;
import com.toadzip.backend.ingest.collection.repository.external.ExternalDataRequestException;
import com.toadzip.backend.ingest.lh.result.repository.LhRecruitmentResultClient;
import com.toadzip.backend.ingest.lh.result.repository.LhRecruitmentResultClient.PublishedFile;
import com.toadzip.backend.ingest.pipeline.domain.DataPipelineCollectionScope;
import com.toadzip.backend.ingest.pipeline.domain.DataPipelineExecutionStatus;
import com.toadzip.backend.ingest.pipeline.domain.DataPipelineType;
import com.toadzip.backend.ingest.pipeline.service.DataPipelineExecutionQueryService;
import com.toadzip.backend.ingest.pipeline.service.DataPipelineExecutionService;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.simple.JdbcClient;

/** LH가 공개한 모집 결과를 받아 저장한다. LH 자료의 응답만 대역이다. */
@IntegrationTest
class RecruitmentResultCollectionIntegrationTest {

    private static final PublishedFile NOVEMBER = new PublishedFile("FILE_1", LocalDate.of(2026, 11, 10));
    private static final PublishedFile DECEMBER = new PublishedFile("FILE_2", LocalDate.of(2026, 12, 10));
    private static final String HEADER = "지역본부,임대유형,공고명,공고일,지자체_시도명,지자체_시군구,주택군,공급호수,모집인원,신청건수,"
            + "발표일,당첨자 최저순위,당첨자 최저점수,예비자 최저순위,예비자 최저점수\r\n";

    @Autowired private DataPipelineExecutionService executions;
    @Autowired private DataPipelineExecutionQueryService query;
    @Autowired private LhRecruitmentResultClient client;
    @Autowired private JdbcClient jdbc;
    @Autowired @Qualifier("dataPipelineExecutor") private Executor executor;
    private final AtomicReference<Runnable> task = new AtomicReference<>();

    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbc.sql("TRUNCATE recruitment_results, external_data_collection_failures").update();
    }

    @BeforeEach
    void captureTask() {
        doAnswer(invocation -> {
            task.set(invocation.getArgument(0));
            return null;
        }).when(executor).execute(any());
    }

    @Test
    void 받은_자료의_줄마다_유형과_시군구와_커트라인을_저장한다() {
        published(NOVEMBER, row("청년매입임대", "2026-09-01", "전북특별자치도", "전주시", "전주 (덕진)", 3, 129, "2순위,8", "2순위,0"),
                row("신혼·신생아매입임대", "2026-06-01", "경상남도", "창원시", "창원", 7, 6, ",", "3순위,"));

        assertThat(run()).isEqualTo(DataPipelineExecutionStatus.COMPLETED);

        assertThat(jdbc.sql("""
                SELECT concat_ws('/', program, announcement_date, province, district, unit_name, recruit_count,
                    applicant_count, winner_rank, winner_score, waitlist_rank, waitlist_score, data_date)
                FROM recruitment_results ORDER BY id
                """).query(String.class).list()).containsExactly(
                "YOUTH/2026-09-01/전북특별자치도/전주시/전주 (덕진)/3/129/2순위/8/2순위/0/2026-11-10",
                "NEWLYWED/2026-06-01/경상남도/창원시/창원/7/6/3순위/2026-11-10");
    }

    @Test
    void 자동_실행은_새_기준일의_자료가_올라왔을_때만_파일을_받아_통째로_바꾼다() {
        published(NOVEMBER, row("청년매입임대", "2026-09-01", "경상남도", "창원시", "창원", 5, 50, ",", ","),
                row("청년매입임대", "2026-09-01", "경상남도", "김해시", "김해", 5, 50, ",", ","));
        runAutomatically();
        runAutomatically();
        verify(client, times(1)).download(NOVEMBER);

        published(DECEMBER, row("청년매입임대", "2026-09-01", "경상남도", "창원시", "창원", 5, 51, ",", ","));
        runAutomatically();

        assertThat(jdbc.sql("SELECT unit_name || applicant_count || data_date FROM recruitment_results")
                .query(String.class).list()).containsExactly("창원512026-12-10");
    }

    @Test
    void 관리자가_직접_시작하면_같은_기준일로_고쳐_올린_자료도_다시_받는다() {
        published(NOVEMBER, row("청년매입임대", "2026-09-01", "경상남도", "창원시", "창원", 5, 50, ",", ","));
        runAutomatically();
        published(NOVEMBER, row("청년매입임대", "2026-09-01", "경상남도", "창원시", "창원", 5, 55, ",", ","));

        runAutomatically();
        assertThat(applicants()).containsExactly(50);
        run();

        assertThat(applicants()).containsExactly(55);
    }

    private List<Integer> applicants() {
        return jdbc.sql("SELECT applicant_count FROM recruitment_results").query(Integer.class).list();
    }

    @ParameterizedTest
    @MethodSource("unreadable")
    void 읽을_수_없는_자료면_앞서_받은_결과를_남기고_실패로_남긴다(String file) {
        published(NOVEMBER, row("청년매입임대", "2026-09-01", "경상남도", "창원시", "창원", 5, 50, ",", ","));
        run();
        when(client.findLatest()).thenReturn(DECEMBER);
        when(client.download(DECEMBER)).thenReturn(file);

        run();

        assertThat(jdbc.sql("SELECT data_date::text FROM recruitment_results").query(String.class).list())
                .containsExactly("2026-11-10");
        assertThat(jdbc.sql("SELECT source FROM external_data_collection_failures").query(String.class).list())
                .containsExactly("LH_RECRUITMENT_RESULT");
    }

    static Stream<String> unreadable() {
        String readable = row("청년매입임대", "2026-12-01", "경상남도", "창원시", "창원", 5, 51, ",", ",");
        return Stream.of("<html>점검 중</html>", HEADER + readable + row("청년매입임대", "2026-12-01", "경상남도",
                "창원시", "가".repeat(301), 5, 51, ",", ","));
    }

    @Test
    void 자료_페이지를_읽지_못하면_파일을_받지_않는다() {
        when(client.findLatest()).thenThrow(new ExternalDataRequestException("파일을 찾지 못했습니다."));

        run();

        verify(client, never()).download(any());
    }

    private void published(PublishedFile file, String... rows) {
        when(client.findLatest()).thenReturn(file);
        when(client.download(file)).thenReturn(HEADER + String.join("", rows));
    }

    /** winner와 waitlist는 '최저순위,최저점수'다. */
    private static String row(String program, String announced, String province, String district, String unit,
            int recruits, int applicants, String winner, String waitlist) {
        return String.join(",", "지역본부", program, "지난 모집", announced, province, district, unit, "1",
                Integer.toString(recruits), Integer.toString(applicants), "2026-10-20", winner, waitlist) + "\r\n";
    }

    private void runAutomatically() {
        executions.startScheduled(DataPipelineType.RECRUITMENT_RESULT_COLLECTION, Instant.now(),
                DataPipelineCollectionScope.INCREMENTAL);
        task.get().run();
    }

    private DataPipelineExecutionStatus run() {
        var accepted = executions.start(DataPipelineType.RECRUITMENT_RESULT_COLLECTION);
        task.get().run();
        return query.find(accepted.executionId()).status();
    }
}
