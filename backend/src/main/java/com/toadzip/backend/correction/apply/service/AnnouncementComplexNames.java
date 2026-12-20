package com.toadzip.backend.correction.apply.service;

import com.toadzip.backend.announcement.complex.domain.AgencyComplex;
import com.toadzip.backend.announcement.complex.repository.AgencyComplexRepository;
import com.toadzip.backend.announcement.supply.dto.SupplySheetInput;
import com.toadzip.backend.announcement.supply.dto.SupplySheetView;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import com.toadzip.backend.housing.service.ComplexChangeHistory;
import com.toadzip.backend.housing.service.DuplicateComplexCheck;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * PDF 보정이 연결한 기존 단지의 이름을 공고의 단지명으로 맞춘다(사용자 결정: 단지 정보는 공고가 가장 정확하다).
 * 믿을 만한 단지명은 기관 원천(LH·GH 공고 상세)이 주소와 함께 알려 준 준비 단지의 이름뿐이다. 공고문 추출의 단지명은 공급표 칸의 줄임
 * 표기('증평송산5')나 띄어 읽힌 글자일 수 있어 쓰지 않는다. 관리자가 고치거나 등록한 단지의 이름은 바꾸지 않는다.
 * 이 단지에 이어진 준비 단지(휴지통이 아닌 공고)의 기관 원천 단지명이 둘 이상이면 공고마다 이름이 흔들리므로 바꾸지 않는다. 같은 주소·공급유형에
 * 그 이름을 이미 쓰는 다른 단지가 있거나 같은 보정에서 먼저 그 이름으로 바꾸기로 한 단지가 있어도 바꾸지 않는다. LH·GH 공고 정제는 단지 이름을 바꾸지 않는다. 막아 둔 마이홈 단지 동기화(단지 정제)를 다시 돌리면 관리자
 * 수정이 없는 단지의 이름은 마이홈 값으로 돌아간다.
 */
@Component
@RequiredArgsConstructor
class AnnouncementComplexNames {
    private final AgencyComplexRepository agencyComplexes;
    private final HousingComplexRepository complexes;
    private final ComplexChangeHistory history;
    private final DuplicateComplexCheck duplicates;

    record Rename(long housingComplexId, String before, String after) { }

    /**
     * 저장할 공급표(after)의 주택형이 고른 단지마다 바꿀 이름을 정한다. 단지의 근거 이름은 그 단지에 이어진 준비 단지(원천에 있고
     * 주소가 있고, 휴지통이 아닌 공고)의 이름이며, 서로 다른 이름이 하나일 때만 바꾼다.
     */
    List<Rename> plan(SupplySheetView after) {
        var complexIds = new TreeSet<Long>();
        after.housingTypes().stream().map(SupplySheetView.HousingType::housingComplexId).filter(Objects::nonNull)
                .forEach(complexIds::add);
        var result = new ArrayList<Rename>();
        // 이번에 바꾸기로 한 (주소, 공급유형, 이름). 같은 보정에서 두 단지가 같은 이름이 되지 않게 먼저 정한 단지만 바꾼다.
        var planned = new HashSet<String>();
        for (long complexId : complexIds) {
            Set<String> announced = new LinkedHashSet<>();
            agencyComplexes.findAllByHousingComplexIdAndAnnouncementAdminDeletedFalse(complexId).stream()
                    .filter(AnnouncementComplexNames::announces)
                    .forEach(source -> announced.add(source.getSourceComplexName().strip()));
            if (announced.size() != 1) {
                continue;
            }
            String name = announced.iterator().next();
            complexes.findById(complexId).filter(complex -> complex.acceptsAnnouncementName()
                    && !complex.getName().equals(name) && !takenByAnother(complex, name)
                    && planned.add(DuplicateComplexCheck.key(name, complex.getSupplyType(),
                            complex.getAddress().getRoadAddress())))
                    .ifPresent(complex -> result.add(new Rename(complexId, complex.getName(), name)));
        }
        return result;
    }

    /** 같은 주소·공급유형에 이미 그 이름을 쓰는 다른 단지가 있으면 이름이 겹치므로 바꾸지 않는다. */
    private boolean takenByAnother(HousingComplex complex, String name) {
        return duplicates.existsOther(complex.getId(), name, complex.getSupplyType(), complex.getAddress().getRoadAddress());
    }

    /** 이름의 근거가 되는 준비 단지: 기관 원천이 주소와 함께 알려 줬고 원천에서 빠지지 않았다. */
    private static boolean announces(AgencyComplex complex) {
        return complex.namedBySource() && complex.isPresentInSource();
    }

    List<String> warnings(List<Rename> renames) {
        return renames.stream().map(rename -> "단지 이름 '" + rename.before() + "'을(를) 공고의 단지명 '" + rename.after()
                + "'(으)로 바꿉니다.").toList();
    }

    /**
     * 이름을 바꿀 수 있는 단지(요청 공급표가 고른 단지)를 id 순서로 잠근다. 미리보기를 다시 계산하기 전에 잠가야 그 사이 커밋된
     * 관리자 단지 수정을 읽고, 공급행 저장이 단지 행에 거는 외래 키 잠금보다 먼저 잡는다.
     */
    void lock(SupplySheetInput sheet) {
        var ids = new TreeSet<Long>();
        sheet.housingTypes().stream().map(SupplySheetInput.HousingType::housingComplexId).filter(Objects::nonNull)
                .forEach(ids::add);
        ids.forEach(complexes::findByIdForUpdate);
    }

    void apply(List<Rename> renames, long announcementId, String actor) {
        for (var rename : renames) {
            var complex = complexes.findByIdForUpdate(rename.housingComplexId()).orElseThrow();
            if (!complex.renameFromAnnouncement(rename.after())) {
                continue;
            }
            var after = new LinkedHashMap<String, Object>();
            after.put("name", rename.after());
            after.put("announcementId", announcementId);
            history.record(complex.getId(), "RENAME_FROM_ANNOUNCEMENT", actor, Map.of("name", rename.before()), after);
        }
    }
}
