package com.toadzip.backend.ingest.refinement.service;

import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.ingest.refinement.domain.AgencyAnnouncementTranslation;
import com.toadzip.backend.ingest.refinement.domain.RevisionRule;
import java.util.Optional;

/**
 * 기관 원천을 공고 값으로 옮기는 번역기. 기관마다 다른 원천 모양과 표기(원천 키, 공급유형 표기, 정정 표시, 첨부 키, 단지 힌트)를 아는 곳은
 * 번역기뿐이고, 정제 순서와 공고에 반영하는 규칙은 기관 공통이다. 번역기는 원천만 보고 기존 공고를 보지 않는다. 원천에 없는 값은
 * null(모름)로 넘기고, 그 값을 어떻게 반영할지는 공고가 정한다.
 *
 * @param <S> 이 기관이 저장한 원천 하나
 */
public interface AgencyAnnouncementTranslator<S> {

    AgencyCode agency();

    /** 이 기관이 공고명에 정정·취소를 표시하는 규칙. */
    RevisionRule revisionRule();

    /** 공고 값으로 옮길 수 없는 원천(공급유형을 정할 수 없는 LH 공고)이면 비어 있다. */
    Optional<AgencyAnnouncementTranslation> translate(S source);
}
