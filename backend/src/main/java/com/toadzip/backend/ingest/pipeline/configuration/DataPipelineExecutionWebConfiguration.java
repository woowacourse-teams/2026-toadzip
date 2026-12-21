package com.toadzip.backend.ingest.pipeline.configuration;

import com.toadzip.backend.ingest.pipeline.controller.IngestExecutionLockInterceptor;
import com.toadzip.backend.writeownership.repository.WriteOwnershipLock;
import com.toadzip.backend.writeownership.service.WriteOwnershipService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration(proxyBeanMethods = false)
@ConditionalOnBean(WriteOwnershipLock.class)
public class DataPipelineExecutionWebConfiguration implements WebMvcConfigurer {

    private final IngestExecutionLockInterceptor executionLockInterceptor;

    public DataPipelineExecutionWebConfiguration(
            WriteOwnershipService ownershipService
    ) {
        this.executionLockInterceptor = new IngestExecutionLockInterceptor(ownershipService);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(executionLockInterceptor)
                .addPathPatterns("/api/admin/ingest/**");
    }
}
