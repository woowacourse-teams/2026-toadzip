package com.toadzip.backend.announcement.supply.service;

import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.supply.domain.LeaseTerms;
import com.toadzip.backend.announcement.supply.domain.SupplyQuota;
import com.toadzip.backend.announcement.supply.domain.SupplyRow;
import com.toadzip.backend.announcement.supply.domain.SupplyRowTarget;
import com.toadzip.backend.announcement.supply.domain.SupplySheet;
import com.toadzip.backend.announcement.supply.repository.LeaseTermsRepository;
import com.toadzip.backend.announcement.supply.repository.SupplyQuotaRepository;
import com.toadzip.backend.announcement.supply.repository.SupplyRowRepository;
import com.toadzip.backend.announcement.supply.repository.SupplyRowTargetRepository;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 공고 공급을 읽는 입구 하나. 공급은 공고문 PDF로 확정한 공고 공급표(정본)뿐이다. 확정하기 전 공고는 보일 공급이 없어 빈 공급표다
 * (기관 API의 공급 값은 쓰지 않는다). 공개 상세·목록, 단지 상세 공급조건, 품질 패널, 신청자격 초안이 함께 쓴다. 호출하는 쪽의
 * 트랜잭션 안에서 쓴다.
 */
@Component
@RequiredArgsConstructor
public class AnnouncementSupplies {
    private final SupplyRowRepository supplyRows;
    private final SupplyRowTargetRepository cells;
    private final SupplyQuotaRepository quotas;
    private final LeaseTermsRepository leases;

    public AnnouncementSupply read(Announcement announcement) {
        return read(List.of(announcement)).get(announcement.getId());
    }

    /** 공고 ID별 공급. 모든 공고가 결과에 있다. */
    public Map<Long, AnnouncementSupply> read(Collection<Announcement> announcements) {
        Map<Long, SupplySheet> canonical = canonical(announcements.stream().filter(Announcement::isSupplyConfirmed)
                .map(Announcement::getId).toList());
        Map<Long, AnnouncementSupply> result = new LinkedHashMap<>();
        for (Announcement announcement : announcements) {
            result.put(announcement.getId(), new AnnouncementSupply(announcement.isSupplyConfirmed(),
                    canonical.getOrDefault(announcement.getId(), SupplySheet.empty())));
        }
        return result;
    }

    private Map<Long, SupplySheet> canonical(List<Long> announcementIds) {
        if (announcementIds.isEmpty()) {
            return Map.of();
        }
        List<SupplyRow> rows = supplyRows.findAllByAnnouncementIdIn(announcementIds);
        if (rows.isEmpty()) {
            return Map.of();
        }
        Map<Long, Long> announcementOfRow = rows.stream()
                .collect(Collectors.toMap(SupplyRow::getId, row -> row.getAnnouncement().getId()));
        Map<Long, List<SupplyRow>> rowsBy = rows.stream()
                .collect(Collectors.groupingBy(row -> row.getAnnouncement().getId()));
        Map<Long, List<SupplyRowTarget>> cellsBy = cells.findAllBySupplyRowIdIn(announcementOfRow.keySet()).stream()
                .collect(Collectors.groupingBy(cell -> announcementOfRow.get(cell.getSupplyRow().getId())));
        Map<Long, List<SupplyQuota>> quotasBy = quotas.findAllByAnnouncementIdIn(announcementIds).stream()
                .collect(Collectors.groupingBy(quota -> quota.getAnnouncement().getId()));
        Map<Long, List<LeaseTerms>> leasesBy = leases.findAllByAnnouncementIdIn(announcementIds).stream()
                .collect(Collectors.groupingBy(lease -> lease.getAnnouncement().getId()));
        Map<Long, SupplySheet> sheets = new HashMap<>();
        rowsBy.forEach((id, announcementRows) -> sheets.put(id, SupplySheet.of(announcementRows,
                cellsBy.getOrDefault(id, List.of()), quotasBy.getOrDefault(id, List.of()),
                leasesBy.getOrDefault(id, List.of()))));
        return sheets;
    }

    /** 공고 공급: 정본을 확정했는지와 보일 공급표. 확정 전이면 공급표가 비어 있다. */
    public record AnnouncementSupply(boolean confirmed, SupplySheet sheet) {
    }
}
