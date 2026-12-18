package com.toadzip.backend.ingest.myhome.collection.announcement.domain;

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
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 지원을 종료한 마이홈 공고 수집이 남긴 원천 행. 원천·실패 조회 SQL이 읽는 테이블이라 매핑만 남긴다. */
@Getter
@Entity
@Table(name = "myhome_announcement_source_rows", uniqueConstraints = @UniqueConstraint(
        columnNames = {"source_id", "request_supply_type_code", "source_order"}
))
@NoArgsConstructor(access = PROTECTED)
public class MyHomeAnnouncementSourceRow {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "source_id", nullable = false)
    private MyHomeAnnouncementSource source;

    @ManyToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "collection_record_id", nullable = false)
    private SourceCollectionRecord collectionRecord;

    @Column(length = 2)
    private String requestSupplyTypeCode;

    private Instant collectedAt;

    @Column(nullable = false)
    private int sourceOrder;

    @Column(nullable = false)
    private boolean active = true;

    @Column(nullable = false)
    private int consecutiveMissCount;

    @Column(length = 100)
    private String lastSeenRunId;

    @Column(nullable = false, length = 100)
    private String pblancId;

    @Column(nullable = false)
    private Integer houseSn;

    @Column(columnDefinition = "text")
    private String sttusNm;

    @Column(columnDefinition = "text")
    private String pblancNm;

    @Column(columnDefinition = "text")
    private String suplyInsttNm;

    @Column(columnDefinition = "text")
    private String houseTyNm;

    @Column(columnDefinition = "text")
    private String suplyTyNm;

    @Column(columnDefinition = "text")
    private String beforePblancId;

    @Column(columnDefinition = "text")
    private String rcritPblancDe;

    @Column(columnDefinition = "text")
    private String przwnerPresnatnDe;

    @Column(columnDefinition = "text")
    private String beginDe;

    @Column(columnDefinition = "text")
    private String endDe;

    @Column(columnDefinition = "text")
    private String refrnc;

    @Column(columnDefinition = "text")
    private String url;

    @Column(columnDefinition = "text")
    private String pcUrl;

    @Column(columnDefinition = "text")
    private String mobileUrl;

    @Column(columnDefinition = "text")
    private String hsmpNm;

    @Column(columnDefinition = "text")
    private String brtcNm;

    @Column(columnDefinition = "text")
    private String signguNm;

    @Column(columnDefinition = "text")
    private String fullAdres;

    @Column(columnDefinition = "text")
    private String rnCodeNm;

    @Column(columnDefinition = "text")
    private String refrnLegaldongNm;

    @Column(columnDefinition = "text")
    private String pnu;

    @Column(columnDefinition = "text")
    private String heatMthdNm;

    @Column(columnDefinition = "text")
    private String totHshldCo;

    private Integer sumSuplyCo;

    private Long rentGtn;

    private Long enty;

    private Long surlus;

    private Long mtRntchrg;
}
