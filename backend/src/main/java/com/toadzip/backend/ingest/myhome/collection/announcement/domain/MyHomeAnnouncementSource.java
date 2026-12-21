package com.toadzip.backend.ingest.myhome.collection.announcement.domain;

import static jakarta.persistence.CascadeType.ALL;
import static jakarta.persistence.FetchType.LAZY;
import static lombok.AccessLevel.PROTECTED;

import com.toadzip.backend.ingest.collection.history.domain.SourceCollectionRecord;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 지원을 종료한 마이홈 공고 수집이 남긴 원천 묶음. 원천·실패 조회 SQL이 읽는 테이블이라 매핑만 남긴다. */
@Getter
@Entity(name = "CollectedMyHomeAnnouncementSource")
@Table(name = "myhome_announcement_source_bundles")
@NoArgsConstructor(access = PROTECTED)
public class MyHomeAnnouncementSource {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Version
    private long version;

    @Column(nullable = false, unique = true, length = 100)
    private String pblancId;

    @ManyToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "last_collection_record_id", nullable = false)
    private SourceCollectionRecord lastCollectionRecord;

    @OneToMany(mappedBy = "source", cascade = ALL, orphanRemoval = true)
    @OrderBy("requestSupplyTypeCode asc, sourceOrder asc")
    private List<MyHomeAnnouncementSourceRow> rows = new ArrayList<>();

    public List<MyHomeAnnouncementSourceRow> getRows() {
        return List.copyOf(rows);
    }
}
