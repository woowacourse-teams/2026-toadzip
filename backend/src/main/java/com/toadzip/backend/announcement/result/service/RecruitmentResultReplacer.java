package com.toadzip.backend.announcement.result.service;

import com.toadzip.backend.announcement.result.domain.PublishedRecruitmentResult;
import com.toadzip.backend.announcement.result.domain.RecruitmentResult;
import com.toadzip.backend.announcement.result.repository.RecruitmentResultRepository;
import com.toadzip.backend.writeownership.service.WriteOwnershipGuard;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 기관이 새로 공개한 모집 결과로 통째로 바꾼다. 공개 자료가 지난 결과를 모두 담고 있어 이전 행을 남기지 않는다. */
@Service
@RequiredArgsConstructor
public class RecruitmentResultReplacer {

    private final RecruitmentResultRepository results;
    private final WriteOwnershipGuard ownership;

    @Transactional
    public void replaceAll(List<RecruitmentResult> published, LocalDate dataDate) {
        ownership.verifyWrite();
        if (published.isEmpty()) {
            throw new IllegalArgumentException("빈 자료로 모집 결과를 바꿀 수 없습니다.");
        }
        results.deleteAllInBatch();
        results.saveAll(published.stream().map(result -> new PublishedRecruitmentResult(result, dataDate)).toList());
    }
}
