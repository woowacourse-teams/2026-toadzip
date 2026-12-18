package com.toadzip.backend.ingest.gh.refinement.service;

import com.toadzip.backend.announcement.domain.SourceKey;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import com.toadzip.backend.ingest.gh.collection.domain.GhAnnouncementSource;
import com.toadzip.backend.ingest.gh.collection.repository.GhAnnouncementSourceRepository;
import com.toadzip.backend.ingest.gh.translation.GhAnnouncementTranslation;
import com.toadzip.backend.ingest.gh.translation.GhAnnouncementTranslator;
import com.toadzip.backend.ingest.refinement.domain.BoardRefinementOutcome;
import com.toadzip.backend.ingest.refinement.domain.RevisionRule;
import com.toadzip.backend.ingest.refinement.service.AgencyAnnouncementRefiner;
import com.toadzip.backend.ingest.refinement.service.AgencyAnnouncementRefiner.Result;
import com.toadzip.backend.ingest.refinement.service.AgencyAnnouncementRefiner.Source;
import com.toadzip.backend.ingest.refinement.service.BoardRefinementAttempt;
import com.toadzip.backend.ingest.refinement.service.BoardRefinementSource;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * GH 원천을 미확정 공고로 정제한다. 식별자는 원천 키(`GH:{공고 번호}`)다. 한 페이지의 원천은 게시일·공고 번호 순으로 정제한다. 원천 값은
 * {@link GhAnnouncementTranslator}가 읽고, 정제 순서는 기관 공통({@link AgencyAnnouncementRefiner})이다. 그다음 지구를 준비 단지로 맞추고
 * GH 제품 단지를 미리 고른다. 지구를 못 읽은 원천은 준비 단지를 그대로 둔다.
 */
@Component
@RequiredArgsConstructor
public class GhAnnouncementRefiner {

    private final GhAnnouncementSourceRepository sources;
    private final HousingComplexRepository housingComplexes;
    private final GhAnnouncementTranslator translator;
    private final AgencyAnnouncementRefiner refiner;
    private final GhAnnouncementComplexLinker complexLinker;

    /** 실행마다 부른다. 단지 색인은 실행마다 새로 만든다. */
    public BoardRefinementSource<GhAnnouncementSource> source() {
        RunComplexIndex run = new RunComplexIndex();
        return new BoardRefinementSource<>(AgencyCode.GH, RevisionRule.GH, GhAnnouncementSource::getSourceKey,
                run::page,
                (source, attempt) -> refine(source, run.index, attempt));
    }

    /** 한 실행의 단지 색인. 실행당 한 번, 정제할 원천이 처음 나올 때 원천을 읽는 트랜잭션 안에서 만든다. */
    private final class RunComplexIndex {

        private GhComplexIndex index;

        private List<GhAnnouncementSource> page(List<String> pbancNos) {
            List<GhAnnouncementSource> targets = sources.findAllByPbancNoIn(pbancNos).stream()
                    .sorted(Comparator.comparing(GhAnnouncementSource::getPostedDate)
                            .thenComparing(GhAnnouncementSource::getPbancNo))
                    .toList();
            if (!targets.isEmpty() && index == null) {
                index = GhComplexIndex.of(housingComplexes.findAll());
            }
            return targets;
        }
    }

    BoardRefinementOutcome refine(GhAnnouncementSource source, GhComplexIndex index, BoardRefinementAttempt attempt) {
        GhAnnouncementTranslation translation = translator.translate(source);
        Result result = refiner.refine(Source.board(SourceKey.parse(source.getSourceKey()), AgencyCode.GH,
                translation.snapshot(), translation.attachments(), RevisionRule.GH));
        BoardRefinementOutcome outcome = result.toBoardOutcome(attempt);
        if (result.announcement() != null && translation.districts() != null) {
            complexLinker.observe(result.announcement(), translation.districts(),
                    Optional.ofNullable(translation.snapshot().supplyType()), index);
        }
        return outcome;
    }
}
