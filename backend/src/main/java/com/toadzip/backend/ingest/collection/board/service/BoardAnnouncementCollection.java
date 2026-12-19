package com.toadzip.backend.ingest.collection.board.service;

import com.toadzip.backend.ingest.collection.dto.ExternalDataCollectionReport;
import com.toadzip.backend.ingest.pipeline.service.IngestExecutionScope;
import java.time.Duration;

/**
 * 기관 게시판 하나를 돌며 공고 원천을 수집한다. 게시판을 읽고 저장하는 방법은 기관의 {@link BoardSource}가, 순회와 재시도는
 * {@link BoardSourceCollector}가 맡고, 여기는 그 기관의 조회 기간과 요청 간격을 묶어 둔다.
 */
public final class BoardAnnouncementCollection {

    private final BoardSource<?, ?> board;
    private final BoardSourceCollector collector;
    private final int lookbackDays;
    private final Duration requestInterval;

    /**
     * @param lookbackDays 게시판에서 거슬러 올라가 조회하는 일수
     * @param requestInterval 요청 사이 간격
     */
    public BoardAnnouncementCollection(BoardSource<?, ?> board, BoardSourceCollector collector, int lookbackDays,
            Duration requestInterval) {
        if (lookbackDays < 0 || requestInterval.isNegative()) {
            throw new IllegalArgumentException(board.agency().name() + " 조회 기간과 요청 간격은 음수일 수 없습니다.");
        }
        this.board = board;
        this.collector = collector;
        this.lookbackDays = lookbackDays;
        this.requestInterval = requestInterval;
    }

    public ExternalDataCollectionReport collect() {
        return collect(BoardPageListener.NONE);
    }

    /** 목록 페이지를 처리할 때마다 listener가 그 페이지의 글을 이어받는다. */
    public ExternalDataCollectionReport collect(BoardPageListener listener) {
        IngestExecutionScope.requireHeld();
        return collector.collect(board, lookbackDays, requestInterval, listener);
    }
}
