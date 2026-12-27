package com.toadzip.backend.correction.apply.service;

import com.toadzip.backend.announcement.complex.repository.AgencyComplexRepository;
import com.toadzip.backend.announcement.complex.repository.AnnouncementComplexRepository;
import com.toadzip.backend.announcement.complex.service.AnnouncementComplexAdminLinks;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.exception.AnnouncementNotFoundException;
import com.toadzip.backend.announcement.home.dto.HomeCount;
import com.toadzip.backend.announcement.home.repository.RecruitedHomeRepository;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.announcement.supply.domain.SupplyRow;
import com.toadzip.backend.announcement.supply.dto.SupplySheetInput;
import com.toadzip.backend.announcement.supply.dto.SupplySheetView;
import com.toadzip.backend.announcement.supply.repository.SupplyRowRepository;
import com.toadzip.backend.announcement.supply.repository.SupplySheetStore;
import com.toadzip.backend.announcement.supply.repository.SupplySheetViewQueryRepository;
import com.toadzip.backend.correction.apply.domain.PdfComplexes;
import com.toadzip.backend.correction.apply.domain.SupplyCorrectionRecord;
import com.toadzip.backend.correction.apply.dto.SupplyCorrection;
import com.toadzip.backend.correction.apply.repository.SupplyCorrectionRecordRepository;
import com.toadzip.backend.datachange.domain.AdminDataChange;
import com.toadzip.backend.datachange.exception.AdminDataConflictException;
import com.toadzip.backend.datachange.exception.AdminDataInvalidException;
import com.toadzip.backend.datachange.exception.AdminDataStaleException;
import com.toadzip.backend.datachange.repository.AdminDataChangeRepository;
import com.toadzip.backend.housing.domain.ComplexHousingTypes;
import com.toadzip.backend.housing.domain.HousingType;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import com.toadzip.backend.housing.repository.HousingTypeRepository;
import jakarta.persistence.EntityManager;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * 공고 공급표 보정(작업실·미리보기·적용). 요청은 저장할 공급표 전체이고 요청에 없는 개체는 지운다. 저장은 공급표 쓰기(SupplySheetStore)
 * 한 곳으로 하며, 관리자 수정 표시는 {@link SupplySheetProtection}의 작업대 규칙으로 정한다. PDF 보정(json-corrections)은 같은 계획·쓰기를
 * PDF 규칙으로 쓰고 이력은 그쪽이 한 건으로 남긴다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class SupplyCorrectionService {

    private final AnnouncementRepository announcements;
    private final SupplyRowRepository rows;
    private final SupplySheetViewQueryRepository sheetViews;
    private final SupplySheetPlanner planner;
    private final SupplySheetStore store;
    private final HousingComplexRepository complexes;
    private final HousingTypeRepository types;
    private final SupplyCorrectionRecordRepository corrections;
    private final AdminDataChangeRepository changes;
    private final AnnouncementComplexAdminLinks adminLinks;
    private final AnnouncementComplexRepository announcementComplexes;
    private final AgencyComplexRepository agencyComplexes;
    private final RecruitedHomeRepository recruitedHomes;
    private final EntityManager entities;
    private final PdfComplexLinking complexLinking;
    private final ReplacedNumberOnlyTypes replacedNumberOnlyTypes;
    private final ObjectMapper json;
    private final Clock clock;

    /** 작업실. snapshotToken은 공급표·공고 단지와 준비 단지 연결을 덮어, 화면이 본 뒤 그중 하나가 바뀌면 저장을 거절한다. */
    public SupplyCorrection.Workspace workspace(long id) {
        var announcement = find(id);
        var sheet = sheetViews.read(id);
        var complexViews = announcementComplexes(announcement, sheet);
        var agencyViews = agencyComplexes(announcement);
        var names = sheet.housingTypes().stream().map(SupplySheetView.HousingType::name).distinct().toList();
        List<String> warnings = new ArrayList<>();
        sheet.housingTypes().stream().filter(type -> type.category() == null).forEach(type ->
                warnings.add(type.complexName() + " · " + type.name() + ": 공급 구분이 없습니다. 저장하려면 정해 주세요."));
        return new SupplyCorrection.Workspace(hash(List.of(sheet, complexViews, agencyViews,
                announcement.isSupplyConfirmed())), announcement.getVersion(), sheet, complexViews, agencyViews, names,
                List.copyOf(warnings), announcement.isSupplyConfirmed());
    }

    private List<SupplyCorrection.AnnouncementComplexView> announcementComplexes(Announcement announcement, SupplySheetView sheet) {
        Map<Long, Integer> homeCounts = recruitedHomes.countByAnnouncementComplex(announcement.getId()).stream()
                .collect(Collectors.toMap(HomeCount::announcementComplexId, count -> Math.toIntExact(count.homes())));
        return announcementComplexes.findAllByAnnouncementOrderByIdAsc(announcement).stream().map(complex -> {
            var linked = complex.soleComplex();
            int rowCount = (int) sheet.housingTypes().stream()
                    .filter(type -> complex.getId().equals(type.announcementComplexId())).count();
            return new SupplyCorrection.AnnouncementComplexView(complex.getId(), complex.getSourceComplexName(),
                    complex.getRoadAddress(), linked == null ? null : linked.getId(), linked == null ? null : linked.getName(),
                    linked == null ? null : complex.getLinkMethod().name(), rowCount, complex.linkedComplexes().size(),
                    homeCounts.getOrDefault(complex.getId(), 0));
        }).toList();
    }

    private List<SupplyCorrection.AgencyComplexView> agencyComplexes(Announcement announcement) {
        return agencyComplexes.findAllByAnnouncementOrderByIdAsc(announcement).stream().map(complex -> {
            var linked = complex.linkedComplex();
            return new SupplyCorrection.AgencyComplexView(complex.getId(), complex.getSourceComplexName(),
                    complex.getRoadAddress(), linked == null ? null : linked.getId(), linked == null ? null : linked.getName(),
                    linked == null ? null : complex.getLinkMethod().name(), complex.isPresentInSource());
        }).toList();
    }

    /**
     * 공고문 PDF 단지마다 어느 단지인지 찾는다(자동 공개와 같은 규칙, {@link PdfComplexLinking}). rentalType은 화면이 보낸 공급유형으로,
     * 화면은 관리자가 미확정 공고 공개에서 고른 공급유형이 있으면 그 값을, 없으면 저장된 공고 값을 보낸다. 보내지 않으면 저장된 공고
     * 값이다. parcels는 트랜잭션을 열기 전에 찾아 둔 지번 주소의 필지다({@link ComplexResolutionService}). 결과의 renamable은 관리자가
     * 고치거나 등록하지 않은 단지인지다. 실제로 이름을 바꾸는지는 다른 공고의 단지명까지 보는 적용 미리보기가 정한다.
     */
    public SupplyCorrection.ComplexResolutions resolveComplexes(long id, RentalType rentalType, PdfComplexes pdf,
            LotParcels parcels) {
        var announcement = find(id);
        var type = rentalType != null ? rentalType : announcement.getSupplyType();
        return complexLinking.resolve(id, type, pdf, parcels);
    }

    /**
     * 공고 단지 하나의 연결 단지를 관리자가 바꾼다(ADMIN). 그 공고 단지의 주택형도 새 단지로 옮긴다(AnnouncementComplexAdminLinks.relink).
     * 화면이 본 뒤 공급정보나 연결이 바뀌었으면 거절한다. 돌려주는 작업실은 옮긴 연결을 보인다.
     * 공급정보 보정은 쓰기 소유권 없이 돌므로 보정과 같은 순서(공고, 단지)로 행을 잠근 뒤 비교하고 연결할 주택형을 고른다.
     */
    @Transactional
    public SupplyCorrection.Workspace linkAnnouncementComplex(long id, long announcementComplexId,
            SupplyCorrection.ComplexLinkRequest request, String actor) {
        var announcement = announcements.findByIdForUpdate(id).orElseThrow(AnnouncementNotFoundException::new);
        announcement.requireOutOfTrash();
        // 잠그기만 한다. 없는 단지와 휴지통 단지는 relink가 거절한다.
        complexes.findByIdForUpdate(request.housingComplexId());
        if (!workspace(id).snapshotToken().equals(request.snapshotToken())) {
            throw new AdminDataStaleException("공급정보가 바뀌었습니다. 최신 값을 다시 불러온 뒤 연결하세요.");
        }
        adminLinks.relink(announcement, announcementComplexId, request.housingComplexId(), actor);
        announcements.flush();
        return workspace(id);
    }

    public SupplyCorrection.Preview preview(long id, SupplyCorrection.Request request) {
        var plan = plan(id, workspace(id), request, SupplySheetProtection.WORKBENCH);
        if (!plan.changed()) { throw new AdminDataInvalidException("변경한 공급정보가 없습니다."); }
        return preview(plan, request);
    }

    /** 이미 읽은 작업실을 기준으로 요청을 저장할 공급표로 정한다. 작업실 토큰이 요청과 다르면 거절한다. */
    SupplySheetPlan plan(long id, SupplyCorrection.Workspace before, SupplyCorrection.Request request,
            SupplySheetProtection protection) {
        if (!before.snapshotToken().equals(request.snapshotToken())) {
            log.warn("event=announcement.supply_correction.conflict_detected announcementId={} check=snapshot "
                    + "requestToken={} currentToken={}", id, shortToken(request.snapshotToken()),
                    shortToken(before.snapshotToken()));
            throw new AdminDataStaleException("등록값이나 원천이 바뀌었습니다. 입력을 보관하고 최신 값과 다시 비교하세요.");
        }
        return planner.plan(find(id), before.sheet(), request.sheet(), protection);
    }

    /**
     * 확인 토큰은 요청·저장할 공급표·공급대상 보호 표시·연결 후보 값과 안내를 덮는다. 안내에는 저장하면 휴지통으로 옮길 주택형이 있어,
     * 미리보기 뒤 그 목록이 바뀌면 확인하지 않은 주택형을 옮기지 않도록 다시 확인하게 한다.
     */
    SupplyCorrection.Preview preview(SupplySheetPlan plan, SupplyCorrection.Request request) {
        return new SupplyCorrection.Preview(hash(List.of(request, plan.after(), new TreeMap<>(plan.targetAdminModified()),
                plan.candidates(), plan.warnings())), plan.before(), plan.after(), plan.warnings(),
                plan.replacedHousingTypes().stream().map(ReplacedNumberOnlyTypes.Notice::message).toList());
    }

    @Transactional
    public SupplyCorrection.Applied apply(long id, SupplyCorrection.Apply request, String actor) {
        var announcement = announcements.findByIdForUpdate(id).orElseThrow(AnnouncementNotFoundException::new);
        String requestHash = hash(request);
        var previous = corrections.findByOperationId(request.correction().operationId());
        if (previous.isPresent()) {
            var applied = previous.get();
            applied.verifyReplay(id, requestHash);
            return new SupplyCorrection.Applied(applied.getChangeId(), true, workspace(id));
        }
        lockComplexes(request.correction().sheet());
        var before = workspace(id);
        var plan = plan(id, before, request.correction(), SupplySheetProtection.WORKBENCH);
        if (!plan.changed()) { throw new AdminDataInvalidException("변경한 공급정보가 없습니다."); }
        confirm(id, preview(plan, request.correction()), request);
        write(announcement, plan, request.correction(), actor);
        var after = workspace(id);
        var change = changes.saveAndFlush(new AdminDataChange("ANNOUNCEMENT", id, "CORRECT_SUPPLY", actor,
                json.writeValueAsString(Map.of("sheet", before.sheet())),
                json.writeValueAsString(audit(after, request.correction()))));
        recordOperation(id, request, change.getId(), announcement.getVersion());
        return new SupplyCorrection.Applied(change.getId(), false, after);
    }

    /**
     * 요청 주택형이 가리키는 단지(요청이 고른 주택형의 단지 포함)를 id 순서로 먼저 잠근다. 미리보기를 다시 계산하기 전에 잠가야 그 사이
     * 커밋된 관리자 주택형 수정을 읽어 토큰이 달라지고, 오래 읽은 주택형으로 그 수정을 덮지 않는다. 쓰기는 PDF 공고 값 반영과 대신한 숫자
     * 형명 주택형 휴지통 이동({@link ReplacedNumberOnlyTypes})에서 단지를 잠근다. 공급행·주택형 저장이 단지 행에 외래 키 공유 잠금을 건
     * 뒤에 처음 잠그면 같은 단지를 저장하는 다른 보정과 서로 기다릴 수 있다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    void lockComplexes(SupplySheetInput sheet) {
        var complexIds = new TreeSet<Long>();
        sheet.housingTypes().stream().map(SupplySheetInput.HousingType::housingComplexId).filter(Objects::nonNull)
                .forEach(complexIds::add);
        var typeIds = sheet.housingTypes().stream().map(SupplySheetInput.HousingType::housingTypeId).filter(Objects::nonNull)
                .toList();
        if (!typeIds.isEmpty()) { complexIds.addAll(types.findComplexIdsByIdIn(typeIds)); }
        complexIds.forEach(complexes::findByIdForUpdate);
    }

    /**
     * 다른 보정 이력 한 건에 공급표 변경을 포함할 때 공급표만 저장한다. 호출자가 같은 잠금 트랜잭션에서 만든 계획을 쓴다.
     * 호출자는 같은 트랜잭션에서 이력을 남긴 뒤 {@link #recordOperation}으로 작업 번호를 그 이력에 연결한다.
     * 저장할 주택형 key(after)별로 연결한 단지 주택형 ID를 돌려준다(이 저장에서 만든 주택형 포함).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    Map<String, Long> writeWithoutHistory(long id, SupplySheetPlan plan, SupplyCorrection.Apply request, String actor) {
        var announcement = announcements.findByIdForUpdate(id).orElseThrow(AnnouncementNotFoundException::new);
        if (corrections.findByOperationId(request.correction().operationId()).isPresent()) {
            throw new AdminDataConflictException("이미 적용한 공급정보 보정 작업입니다. 최신값을 다시 확인하세요.");
        }
        confirm(id, preview(plan, request.correction()), request);
        return write(announcement, plan, request.correction(), actor);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordOperation(long id, SupplyCorrection.Apply request, long changeId, long announcementVersion) {
        corrections.save(new SupplyCorrectionRecord(request.correction().operationId(), id, hash(request),
                changeId, announcementVersion));
    }

    /** 공급표 보정 이력의 변경 후 값. 다른 보정 이력에 포함할 때도 같은 필드를 남긴다. */
    public Map<String, Object> audit(SupplyCorrection.Workspace after, SupplyCorrection.Request correction) {
        var audit = new LinkedHashMap<String, Object>();
        audit.put("sheet", after.sheet());
        audit.put("reason", correction.reason().strip());
        audit.put("sourceUrl", correction.sourceUrl());
        audit.put("sourcePage", correction.sourcePage());
        audit.put("operationId", correction.operationId());
        return audit;
    }

    private void confirm(long id, SupplyCorrection.Preview preview, SupplyCorrection.Apply request) {
        if (!preview.confirmationToken().equals(request.confirmationToken())) {
            log.warn("event=announcement.supply_correction.conflict_detected announcementId={} check=confirmation "
                    + "requestToken={} currentToken={}", id, shortToken(request.confirmationToken()),
                    shortToken(preview.confirmationToken()));
            throw new AdminDataStaleException("미리보기 이후 선택한 단지·주택형 또는 변경안이 바뀌었습니다. 다시 확인하세요.");
        }
    }

    /**
     * 계획한 공급표를 쓴다. 관리자가 제외해 보이지 않던 옛 공급행은 먼저 지운다. 남겨 두면 같은 이름의 새 주택형이 그 행을 자연 키로
     * 차지해 다시 보이지 않게 된다. 공급표 쓰기는 관리자 수정 표시를 다루지 않으므로 쓴 뒤 주택형마다 계획한 표시로 맞춘다.
     */
    private Map<String, Long> write(Announcement announcement, SupplySheetPlan plan, SupplyCorrection.Request request,
            String actor) {
        announcement.recordAdminChange(clock.instant());
        announcements.flush();
        rows.deleteAll(rows.findAllByAnnouncement(announcement).stream().filter(SupplyRow::isAdminExcluded).toList());
        rows.flush();
        var created = createTypes(plan.after(), request);
        var announcementComplexIds = adminLinks.ensure(announcement, plan.after().housingTypes(), plan.links(),
                request.sheet().complexes(), actor);
        var saved = store.replace(announcement, plan.draft(created, announcementComplexIds));
        Map<String, SupplyRow> written = new LinkedHashMap<>();
        saved.housingTypes().forEach((key, rowId) -> written.put(key, rows.findById(rowId).orElseThrow()));
        adminLinks.apply(plan.links(), written, actor);
        adminLinks.unlinkEmptied(announcement, plan.before().housingTypes(), plan.after().housingTypes(),
                announcementComplexIds, actor);
        announcements.flush();
        List<Long> modified = new ArrayList<>();
        List<Long> unmodified = new ArrayList<>();
        plan.after().housingTypes().forEach(type -> (type.adminModified() ? modified : unmodified)
                .add(saved.housingTypes().get(type.key())));
        if (!modified.isEmpty()) { rows.markAdminModified(modified, true); }
        if (!unmodified.isEmpty()) { rows.markAdminModified(unmodified, false); }
        written.values().forEach(entities::refresh);
        Map<String, Long> typeIds = new LinkedHashMap<>();
        plan.after().housingTypes().forEach(type -> {
            Long typeId = type.housingTypeId() != null ? type.housingTypeId() : created.get(type.key());
            if (typeId != null) { typeIds.put(type.key(), typeId); }
        });
        replacedNumberOnlyTypes.moveToTrash(plan.after(), typeIds, actor);
        return typeIds;
    }

    /** 새 주택형은 한 저장에서 같은 단지·이름이면 주택형이 달라도 하나만 만들어 함께 쓴다(계획이 면적이 같음을 확인한다). */
    private Map<String, Long> createTypes(SupplySheetView after, SupplyCorrection.Request request) {
        Map<String, HousingType> byName = new HashMap<>();
        Map<Long, ComplexHousingTypes> complexTypes = new HashMap<>();
        Map<String, Long> result = new HashMap<>();
        for (var type : after.housingTypes()) {
            var value = type.newHousingType();
            if (value == null) { continue; }
            long complexId = type.housingComplexId();
            var housingType = byName.computeIfAbsent(SupplySheetRules.newTypeKey(type), key -> types.save(
                    complexTypes.computeIfAbsent(complexId,
                                    id -> ComplexHousingTypes.ofIncludingTrash(types.findAllIncludingTrashByHousingComplexId(id)))
                            .createFromAnnouncement(complexes.findById(complexId).orElseThrow(),
                                    "MANUAL:" + request.operationId() + ":" + type.key(), value.name(), value.exclusiveArea(),
                                    value.supplyArea(), null)));
            result.put(type.key(), housingType.getId());
        }
        return result;
    }

    private Announcement find(long id) {
        var result = announcements.findById(id).orElseThrow(AnnouncementNotFoundException::new);
        result.requireOutOfTrash();
        return result;
    }

    private static String shortToken(String token) {
        return token == null ? null : token.substring(0, Math.min(12, token.length()));
    }

    private String hash(Object value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(json.writeValueAsString(value).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
