package com.toadzip.backend.ingest.sh;

import com.toadzip.backend.ingest.collection.board.service.BoardAnnouncementCollection;
import com.toadzip.backend.ingest.collection.board.service.BoardSourceCollector;
import com.toadzip.backend.ingest.collection.configuration.ShCollectionProperties;
import com.toadzip.backend.ingest.sh.collection.domain.ShAnnouncementSource;
import com.toadzip.backend.ingest.sh.collection.repository.ShAnnouncementSourceRepository;
import com.toadzip.backend.ingest.sh.collection.service.ShAnnouncementBoardSource;
import com.toadzip.backend.ingest.sh.translation.ShAnnouncementTranslator;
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
 * SH 게시판 공고 수집·정제의 조립. SH가 정하는 것은 게시판을 읽는 법(수집), 번역기, 저장한 원천을 정제 순서로 읽는 법뿐이고, 나머지는
 * 게시판 기관 공통이다. 공고 단지·공급행은 본문에 원천이 없어 만들지 않는다(PDF 보정에 맡긴다).
 */
@Configuration(proxyBeanMethods = false)
class ShAnnouncementConfiguration {

    @Bean
    BoardAnnouncementCollection shAnnouncementCollection(ShAnnouncementBoardSource board,
            BoardSourceCollector collector, ShCollectionProperties properties) {
        return new BoardAnnouncementCollection(board, collector, properties.lookbackDays(),
                properties.requestInterval());
    }

    /** 한 페이지의 원천은 등록일·게시글 번호 순으로 정제한다. */
    @Bean
    BoardRefinementSource<ShAnnouncementSource> shRefinementSource(ShAnnouncementTranslator translator,
            ShAnnouncementSourceRepository sources) {
        return BoardRefinementSource.of(translator, ShAnnouncementSource::getSourceKey,
                keys -> sources.findAllBySeqIn(keys).stream()
                        .sorted(Comparator.comparing(ShAnnouncementSource::getRegisteredDate)
                                .thenComparing(ShAnnouncementSource::getSeq))
                        .toList());
    }

    @Bean
    DataPipelineJob shAnnouncementJob(
            @Qualifier("shAnnouncementCollection") BoardAnnouncementCollection collection,
            BoardRefinementSource<ShAnnouncementSource> source, BoardAnnouncementRefinementService refinement) {
        return new BoardAnnouncementJob<>(DataPipelineStep.COLLECT_REFINE_SH_ANNOUNCEMENTS, collection::collect,
                source, refinement);
    }
}
