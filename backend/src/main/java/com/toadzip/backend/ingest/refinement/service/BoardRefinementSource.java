package com.toadzip.backend.ingest.refinement.service;

import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.ingest.refinement.domain.AgencyAnnouncementTranslation;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * 게시판 기관 정제에서 기관이 정하는 것. 번역·정제·정정공고 잇기·실패 기록·결과 집계는 {@link BoardAnnouncementRefinementService}가 기관
 * 공통으로 한다.
 *
 * @param sourceKey 실패 기록에 쓰는 원천 키. 번역하다 실패한 원천도 기록하도록 번역 전에 읽는다
 * @param page 수집한 게시글 번호로 저장된 원천을 정제할 순서대로 읽는다. 저장된 원천이 없는 번호는 빠진다. 원천을 읽는 트랜잭션 안에서 부른다
 * @param complexObserver 정제한 공고에 준비 단지 힌트를 맞춘다. 실행마다 하나를 받아 실행 동안의 상태(단지 색인)를 가질 수 있고, 원천마다
 *         정제와 같은 트랜잭션 안에서 부른다
 */
public record BoardRefinementSource<S>(
        AgencyAnnouncementTranslator<S> translator, Function<S, String> sourceKey,
        Function<List<String>, List<S>> page,
        Supplier<BiConsumer<Announcement, AgencyAnnouncementTranslation>> complexObserver
) {

    /** 준비 단지 힌트가 없는 기관의 원천. */
    public static <S> BoardRefinementSource<S> of(AgencyAnnouncementTranslator<S> translator,
            Function<S, String> sourceKey, Function<List<String>, List<S>> page) {
        return new BoardRefinementSource<>(translator, sourceKey, page, () -> (announcement, translation) -> { });
    }
}
