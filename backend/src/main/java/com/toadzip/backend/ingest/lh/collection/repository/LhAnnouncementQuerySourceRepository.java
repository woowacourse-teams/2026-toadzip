package com.toadzip.backend.ingest.lh.collection.repository;

import com.toadzip.backend.ingest.collection.history.domain.CollectionSource;
import com.toadzip.backend.ingest.lh.collection.domain.LhAnnouncementQuerySource;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LhAnnouncementQuerySourceRepository extends JpaRepository<LhAnnouncementQuerySource, Long> {

    Optional<LhAnnouncementQuerySource> findBySourceAndQueryHash(CollectionSource source, String queryHash);

    Optional<LhAnnouncementQuerySource> findBySourceAndPanIdAndRequestHash(
            CollectionSource source, String panId, String requestHash);

    /** 이 공고를 조회한 조건을 최근 수집부터 읽는다. 조건의 파라미터도 함께 읽는다. */
    @Query("""
            SELECT DISTINCT source
            FROM LhAnnouncementQuerySource source
            JOIN FETCH source.requestParameters
            WHERE source.source = :source AND source.panId = :panId
            ORDER BY source.collectedAt DESC NULLS LAST, source.id DESC
            """)
    List<LhAnnouncementQuerySource> findAllWithParameters(@Param("source") CollectionSource source,
            @Param("panId") String panId);
}
