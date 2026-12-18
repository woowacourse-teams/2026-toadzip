package com.toadzip.backend.ingest.pipeline.job;

import com.toadzip.backend.ingest.domain.IngestStepReport;
import com.toadzip.backend.ingest.pipeline.domain.DataPipelineStep;
import java.util.function.Supplier;

/** 파이프라인 단계 하나가 할 일. 단계마다 빈 하나가 있고, 실행기는 단계로 빈을 골라 부르기만 한다. */
public interface DataPipelineJob {

    DataPipelineStep step();

    IngestStepReport run();

    /** 서비스 호출 하나로 끝나는 단계. */
    static DataPipelineJob of(DataPipelineStep step, Supplier<? extends IngestStepReport> work) {
        return new DataPipelineJob() {

            @Override
            public DataPipelineStep step() {
                return step;
            }

            @Override
            public IngestStepReport run() {
                return work.get();
            }
        };
    }
}
