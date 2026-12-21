package com.toadzip.backend.ingest.pipeline.service;

import com.toadzip.backend.ingest.pipeline.domain.DataPipelineStep;
import com.toadzip.backend.ingest.pipeline.job.DataPipelineJob;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * 파이프라인 단계마다 그 단계의 job({@link DataPipelineJob})을 부르고, 결과를 단계 결과 계약으로 바꾼다.
 * 지원을 종료한 단계({@link DataPipelineStep#isRetired()})는 지난 실행 이력으로만 남아 실행하지 않는다.
 */
@Component
class DataPipelineStepExecutor {

    private final Map<DataPipelineStep, DataPipelineJob> jobs = new EnumMap<>(DataPipelineStep.class);
    private final DataPipelineStepResultAdapter resultAdapter;

    /** 실행하는 단계마다 job이 정확히 하나 있고 지원을 종료한 단계에는 없어야 한다. 어긋나면 애플리케이션을 띄우지 않는다. */
    DataPipelineStepExecutor(List<DataPipelineJob> jobs, DataPipelineStepResultAdapter resultAdapter) {
        this.resultAdapter = resultAdapter;
        for (DataPipelineJob job : jobs) {
            if (this.jobs.putIfAbsent(job.step(), job) != null) {
                throw new IllegalStateException("한 단계에 job이 둘 이상입니다: " + job.step());
            }
        }
        for (DataPipelineStep step : DataPipelineStep.values()) {
            if (step.isRetired() == this.jobs.containsKey(step)) {
                throw new IllegalStateException(step.isRetired()
                        ? "지원을 종료한 단계에 job이 있습니다: " + step
                        : "실행할 job이 없는 단계입니다: " + step);
            }
        }
    }

    DataPipelineStepResult execute(DataPipelineStep step) {
        if (step.isRetired()) {
            throw new IllegalStateException("지원을 종료한 단계는 실행하지 않습니다: " + step);
        }
        return resultAdapter.adapt(jobs.get(step).run());
    }
}
