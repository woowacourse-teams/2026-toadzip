package com.toadzip.backend.ingest.gh;

import com.toadzip.backend.ingest.collection.board.service.BoardAnnouncementCollection;
import com.toadzip.backend.ingest.collection.board.service.BoardSourceCollector;
import com.toadzip.backend.ingest.collection.configuration.GhCollectionProperties;
import com.toadzip.backend.ingest.gh.collection.domain.GhAnnouncementSource;
import com.toadzip.backend.ingest.gh.collection.repository.GhAnnouncementSourceRepository;
import com.toadzip.backend.ingest.gh.collection.service.GhAnnouncementBoardSource;
import com.toadzip.backend.ingest.gh.refinement.service.GhAnnouncementComplexLinker;
import com.toadzip.backend.ingest.gh.translation.GhAnnouncementTranslator;
import com.toadzip.backend.ingest.pipeline.domain.DataPipelineStep;
import com.toadzip.backend.ingest.pipeline.job.BoardAnnouncementJob;
import com.toadzip.backend.ingest.pipeline.job.DataPipelineJob;
import com.toadzip.backend.ingest.refinement.service.BoardAnnouncementRefinementService;
import com.toadzip.backend.ingest.refinement.service.BoardRefinementSource;
import java.util.Comparator;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * GH 게시판 공고 수집·정제의 조립. GH가 정하는 것은 게시판을 읽는 법(수집), 번역기, 저장한 원천을 정제 순서로 읽는 법, 지구를 준비 단지로
 * 맞추는 법뿐이고, 나머지는 게시판 기관 공통이다.
 */
@Configuration(proxyBeanMethods = false)
class GhAnnouncementConfiguration {

    @Bean
    BoardAnnouncementCollection ghAnnouncementCollection(GhAnnouncementBoardSource board,
            BoardSourceCollector collector, GhCollectionProperties properties) {
        return new BoardAnnouncementCollection(board, collector, properties.lookbackDays(),
                properties.requestInterval());
    }

    /** 한 페이지의 원천은 게시일·공고 번호 순으로 정제하고, 정제한 공고에 지구를 준비 단지로 맞춘다. */
    @Bean
    BoardRefinementSource<GhAnnouncementSource> ghRefinementSource(GhAnnouncementTranslator translator,
            GhAnnouncementSourceRepository sources,
            GhAnnouncementComplexLinker complexLinker) {
        return new BoardRefinementSource<>(translator, GhAnnouncementSource::getSourceKey,
                keys -> sources.findAllByPbancNoIn(keys).stream()
                        .sorted(Comparator.comparing(GhAnnouncementSource::getPostedDate)
                                .thenComparing(GhAnnouncementSource::getPbancNo))
                        .toList(),
                complexLinker::observer);
    }

    @Bean
    DataPipelineJob ghAnnouncementJob(
            @Qualifier("ghAnnouncementCollection") BoardAnnouncementCollection collection,
            BoardRefinementSource<GhAnnouncementSource> source, BoardAnnouncementRefinementService refinement) {
        return new BoardAnnouncementJob<>(DataPipelineStep.COLLECT_REFINE_GH_ANNOUNCEMENTS, collection::collect,
                source, refinement);
    }
}
