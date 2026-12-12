package com.toadzip.backend.ingest.lh.collection.supply.domain;

import static jakarta.persistence.FetchType.LAZY;
import static lombok.AccessLevel.PROTECTED;

import com.toadzip.backend.ingest.lh.collection.domain.LhAnnouncementQuerySource;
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

// 공급 수집은 지웠지만 테이블은 다음 마이그레이션에서 지운다. 그때까지 테스트 스키마(ddl-auto)에도 표를 두려고 매핑만 남긴다.
@Getter
@Entity
@Table(name = "lh_announcement_supply_rows", uniqueConstraints = @UniqueConstraint(
        columnNames = {"source_id", "source_order"}))
@NoArgsConstructor(access = PROTECTED)
public class LhAnnouncementSupplyRow {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "source_id", nullable = false)
    private LhAnnouncementQuerySource source;

    @Column(nullable = false)
    private int sourceOrder;

    private Instant collectedAt;

    @Column(columnDefinition = "text")
    private String complexLabel;

    @Column(columnDefinition = "text")
    private String typeName;

    @Column(columnDefinition = "text")
    private String exclusiveArea;

    @Column(columnDefinition = "text")
    private String supplyArea;

    @Column(columnDefinition = "text")
    private String totalUnitCount;

    @Column(columnDefinition = "text")
    private String suppliedUnitCount;

    @Column(columnDefinition = "text")
    private String depositText;

    @Column(columnDefinition = "text")
    private String monthlyRentText;
}
