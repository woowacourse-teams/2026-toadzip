package com.toadzip.backend.announcement.result.service;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.toMap;

import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.exception.AnnouncementNotFoundException;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.announcement.result.domain.PastResults;
import com.toadzip.backend.announcement.result.domain.PurchasedRentalProgram;
import com.toadzip.backend.announcement.result.domain.RecruitmentPlace;
import com.toadzip.backend.announcement.result.domain.RecruitmentResult;
import com.toadzip.backend.announcement.result.dto.PastResultsResponse;
import com.toadzip.backend.announcement.result.repository.RecruitingUnitRepository;
import com.toadzip.backend.announcement.result.repository.RecruitmentResultRepository;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.RentalType;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 공고에서 신청할 곳마다, 같은 유형으로 먼저 모집했던 결과를 찾는다. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PastResultQueryService {

    private static final int ROUND_LIMIT = 5;

    private final AnnouncementRepository announcements;
    private final RecruitingUnitRepository units;
    private final RecruitmentResultRepository results;

    public PastResultsResponse get(long announcementId) {
        Announcement announcement = announcements.findDetailById(announcementId)
                .filter(value -> !value.isAdminDeleted() && value.isPublished())
                .orElseThrow(AnnouncementNotFoundException::new);
        Optional<PurchasedRentalProgram> program = program(announcement);
        if (program.isEmpty()) {
            return PastResultsResponse.empty(null);
        }
        return find(program.get(), RecruitingUnit.from(units.findAllByAnnouncementId(announcementId)),
                announcement.firstPostedDate());
    }

    /** 결과 자료는 LH 매입임대만 담는다. 행복주택 이름에도 '청년', '신혼'이 있어 이름보다 공급유형을 먼저 본다. */
    private static Optional<PurchasedRentalProgram> program(Announcement announcement) {
        if (announcement.getSupplyType() != RentalType.PURCHASED_RENTAL
                || announcement.getProvider() != AgencyCode.LH) {
            return Optional.empty();
        }
        return PurchasedRentalProgram.fromAnnouncementName(announcement.getName());
    }

    private PastResultsResponse find(PurchasedRentalProgram program, List<RecruitingUnit> recruiting,
            LocalDate firstPostedDate) {
        List<RecruitmentPlace> places = recruiting.stream().map(RecruitingUnit::place).distinct().toList();
        if (places.isEmpty()) {
            return PastResultsResponse.empty(program);
        }
        Map<RecruitmentPlace, PastResults> byPlace = results.findAllIn(program, places).stream()
                .filter(result -> result.announcementDate().isBefore(firstPostedDate))
                .collect(groupingBy(RecruitmentResult::place)).entrySet().stream()
                .collect(toMap(Map.Entry::getKey, entry -> PastResults.of(entry.getValue())));
        if (byPlace.isEmpty()) {
            return PastResultsResponse.empty(program);
        }
        return PastResultsResponse.of(program, results.findDataDate().orElseThrow(),
                recruiting.stream().filter(unit -> byPlace.containsKey(unit.place()))
                        .map(unit -> PastResultsResponse.Unit.of(unit.name(), unit.place(),
                                byPlace.get(unit.place()).ofUnit(unit.name(), ROUND_LIMIT))).toList(),
                places.stream().filter(byPlace::containsKey)
                        .map(place -> PastResultsResponse.District.of(place, byPlace.get(place).latest(ROUND_LIMIT)))
                        .toList());
    }

    /** 신청할 곳과 그 건물이 있는 시·군·구. 건물이 여러 시·군·구에 있으면 곳마다 하나다. */
    private record RecruitingUnit(String name, RecruitmentPlace place) {

        static List<RecruitingUnit> from(List<RecruitingUnitRepository.UnitAddress> addresses) {
            return addresses.stream().flatMap(RecruitingUnit::of).distinct().toList();
        }

        private static Stream<RecruitingUnit> of(RecruitingUnitRepository.UnitAddress address) {
            return RecruitmentPlace.ofRoadAddress(address.roadAddress()).stream()
                    .map(place -> new RecruitingUnit(address.unitName(), place));
        }
    }
}
