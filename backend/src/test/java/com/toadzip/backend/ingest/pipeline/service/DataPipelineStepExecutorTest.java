package com.toadzip.backend.ingest.pipeline.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.toadzip.backend.ingest.collection.dto.ExternalDataCollectionReport;
import com.toadzip.backend.ingest.gh.collection.service.GhAnnouncementCollectionService;
import com.toadzip.backend.ingest.gh.refinement.service.GhAnnouncementRefiner;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.service.LhAnnouncementCatalogCollectionService;
import com.toadzip.backend.ingest.lh.collection.leasecatalog.service.LhLeaseCatalogCollectionService;
import com.toadzip.backend.ingest.lh.collection.service.LhAnnouncementExternalCollectionService;
import com.toadzip.backend.ingest.lh.enrichment.service.LhHousingTypeHouseholdEnrichmentService;
import com.toadzip.backend.ingest.lh.refinement.service.LhAnnouncementRefinementService;
import com.toadzip.backend.ingest.pipeline.domain.DataPipelineStep;
import com.toadzip.backend.ingest.pipeline.job.DataPipelineJob;
import com.toadzip.backend.ingest.pipeline.job.DataPipelineJobsFixture;
import com.toadzip.backend.ingest.pipeline.repository.DataPipelineExecutionRepository;
import com.toadzip.backend.ingest.refinement.service.BoardAnnouncementRefinementService;
import com.toadzip.backend.ingest.sh.collection.service.ShAnnouncementCollectionService;
import com.toadzip.backend.ingest.sh.refinement.service.ShAnnouncementRefiner;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class DataPipelineStepExecutorTest {

    private final DataPipelineStepResultAdapter adapter = new DataPipelineStepResultAdapter(JsonMapper.builder().build());

    @Test
    void 실행하는_단계마다_job이_하나씩_있으면_그_단계의_job을_부른다() {
        var executor = new DataPipelineStepExecutor(jobsForRunningSteps(), adapter);

        var result = executor.execute(DataPipelineStep.COLLECT_REFINE_GH_ANNOUNCEMENTS);

        assertThat(result.serverResponse()).contains("COLLECT_REFINE_GH_ANNOUNCEMENTS");
    }

    @Test
    void 지원을_종료한_단계는_job을_찾지_않고_거절한다() {
        var executor = new DataPipelineStepExecutor(jobsForRunningSteps(), adapter);

        assertThatThrownBy(() -> executor.execute(DataPipelineStep.MAP_SH_ANNOUNCEMENTS))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("지원을 종료한 단계는 실행하지 않습니다: MAP_SH_ANNOUNCEMENTS");
    }

    @Test
    void 실행하는_단계의_job이_빠지면_만들지_않는다() {
        var jobs = jobsForRunningSteps();
        jobs.removeIf(job -> job.step() == DataPipelineStep.MAP_LH_ANNOUNCEMENTS);

        assertThatThrownBy(() -> new DataPipelineStepExecutor(jobs, adapter))
                .hasMessage("실행할 job이 없는 단계입니다: MAP_LH_ANNOUNCEMENTS");
    }

    @Test
    void 한_단계에_job이_둘이면_만들지_않는다() {
        var jobs = jobsForRunningSteps();
        jobs.add(job(DataPipelineStep.COLLECT_REFINE_SH_ANNOUNCEMENTS));

        assertThatThrownBy(() -> new DataPipelineStepExecutor(jobs, adapter))
                .hasMessage("한 단계에 job이 둘 이상입니다: COLLECT_REFINE_SH_ANNOUNCEMENTS");
    }

    @Test
    void 지원을_종료한_단계에_job이_있으면_만들지_않는다() {
        var jobs = jobsForRunningSteps();
        jobs.add(job(DataPipelineStep.COLLECT_MYHOME_COMPLEXES));

        assertThatThrownBy(() -> new DataPipelineStepExecutor(jobs, adapter))
                .hasMessage("지원을 종료한 단계에 job이 있습니다: COLLECT_MYHOME_COMPLEXES");
    }

    @Test
    void 운영_job_구성은_실행하는_단계를_빠짐없이_하나씩_맡는다() {
        assertThatCode(() -> new DataPipelineStepExecutor(
                DataPipelineJobsFixture.jobs(
                        mock(LhLeaseCatalogCollectionService.class),
                        mock(LhAnnouncementCatalogCollectionService.class),
                        mock(LhAnnouncementExternalCollectionService.class),
                        mock(LhHousingTypeHouseholdEnrichmentService.class),
                        mock(LhAnnouncementRefinementService.class),
                        mock(ShAnnouncementCollectionService.class),
                        mock(GhAnnouncementCollectionService.class),
                        mock(ShAnnouncementRefiner.class),
                        mock(GhAnnouncementRefiner.class),
                        mock(BoardAnnouncementRefinementService.class),
                        mock(DataPipelineExecutionRepository.class)
                ), adapter)).doesNotThrowAnyException();
    }

    private static List<DataPipelineJob> jobsForRunningSteps() {
        return new ArrayList<>(Arrays.stream(DataPipelineStep.values())
                .filter(step -> !step.isRetired())
                .map(DataPipelineStepExecutorTest::job)
                .toList());
    }

    private static DataPipelineJob job(DataPipelineStep step) {
        return DataPipelineJob.of(step, () -> new ExternalDataCollectionReport(step.name(), 1, 0, 1));
    }
}
