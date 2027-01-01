package com.toadzip.backend.announcement.result.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 기관이 공개한 자료에서 받은 모집 결과 한 줄. 새 자료를 받으면 모두 지우고 다시 넣는다. */
@Getter
@Entity
@Table(name = "recruitment_results")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PublishedRecruitmentResult {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Embedded
    private RecruitmentResult result;

    /** 자료의 기준일. 한 번에 받은 줄은 모두 같다. */
    @Column(nullable = false)
    private LocalDate dataDate;

    public PublishedRecruitmentResult(RecruitmentResult result, LocalDate dataDate) {
        this.result = result;
        this.dataDate = dataDate;
    }
}
