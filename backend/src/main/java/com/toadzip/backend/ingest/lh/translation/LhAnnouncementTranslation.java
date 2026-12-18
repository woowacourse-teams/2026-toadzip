package com.toadzip.backend.ingest.lh.translation;

import com.toadzip.backend.announcement.domain.AgencyAnnouncementSnapshot;
import com.toadzip.backend.ingest.lh.translation.LhAnnouncementEnrichmentMapper.LhAnnouncementEnrichmentData;
import java.util.List;

/**
 * LH 공고목록·상세 하나를 번역한 결과다. 공급유형을 정할 수 있는 원천만 번역하므로 {@code snapshot.supplyType()}은 null이 아니다.
 *
 * @param rows 공고에 맞출 LH 일정·첨부 행
 * @param complexes 준비 단지 힌트. 준비 단지에 쓰는 일은 정제가 한다.
 */
public record LhAnnouncementTranslation(
        AgencyAnnouncementSnapshot snapshot,
        LhAnnouncementEnrichmentData rows,
        List<LhDetailComplex> complexes
) {
}
