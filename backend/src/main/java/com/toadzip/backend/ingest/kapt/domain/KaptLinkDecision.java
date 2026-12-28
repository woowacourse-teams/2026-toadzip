package com.toadzip.backend.ingest.kapt.domain;

import static jakarta.persistence.FetchType.LAZY;
import static lombok.AccessLevel.PROTECTED;

import com.toadzip.backend.housing.domain.HousingComplex;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import java.util.Optional;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/** 관리자가 두꺼비집 단지에 정한 K-apt 단지. {@link KaptComplexLinker}가 자동으로 잇는 것보다 먼저다. */
@Entity
@Table(name = "kapt_link_decisions")
@NoArgsConstructor(access = PROTECTED)
public class KaptLinkDecision {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "housing_complex_id", nullable = false, unique = true)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private HousingComplex housingComplex;

    /** 비어 있으면 이을 곳이 없다고 정한 것이다. */
    @Column(length = 20)
    private String kaptCode;

    public static KaptLinkDecision of(HousingComplex complex) {
        KaptLinkDecision decision = new KaptLinkDecision();
        decision.housingComplex = complex;
        return decision;
    }

    public void choose(String chosenKaptCode) {
        kaptCode = chosenKaptCode;
    }

    public long housingComplexId() {
        return housingComplex.getId();
    }

    public Optional<String> kaptCode() {
        return Optional.ofNullable(kaptCode);
    }
}
