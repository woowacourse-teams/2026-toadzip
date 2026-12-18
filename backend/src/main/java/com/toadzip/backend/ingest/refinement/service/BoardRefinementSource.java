package com.toadzip.backend.ingest.refinement.service;

import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.ingest.refinement.domain.BoardRefinementOutcome;
import com.toadzip.backend.ingest.refinement.domain.RevisionRule;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * 게시판 기관 정제에서 기관마다 다른 값. 페이지 정제·정정공고 다시 잇기·실패 기록·결과 집계는 {@link BoardAnnouncementRefinementService}가
 * 기관 공통으로 한다.
 *
 * @param page 수집한 게시글 번호로 저장된 원천을 정제할 순서대로 읽는다. 저장된 원천이 없는 번호는 빠진다. 원천을 읽는 트랜잭션 안에서 부른다
 * @param refiner 원천 하나를 정제한다. 원천마다 한 트랜잭션 안에서 부른다
 */
public record BoardRefinementSource<S>(
        AgencyCode agency, RevisionRule revisionRule, Function<S, String> sourceKey,
        Function<List<String>, List<S>> page, BiFunction<S, BoardRefinementAttempt, BoardRefinementOutcome> refiner
) {
}
