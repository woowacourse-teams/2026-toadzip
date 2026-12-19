package com.toadzip.backend.correction.apply.service;

import com.toadzip.backend.announcement.attachment.domain.AnnouncementAttachment;
import com.toadzip.backend.announcement.attachment.repository.AnnouncementAttachmentRepository;
import com.toadzip.backend.announcement.complex.domain.AnnouncementHousingComplex;
import com.toadzip.backend.announcement.complex.repository.AnnouncementHousingComplexRepository;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementPublished;
import com.toadzip.backend.announcement.dto.request.AdminAnnouncementUpdateRequest;
import com.toadzip.backend.announcement.exception.AnnouncementNotFoundException;
import com.toadzip.backend.announcement.registration.dto.AdminAnnouncementImportRequest;
import com.toadzip.backend.announcement.registration.dto.AdminAnnouncementImportRequest.AttachmentRequest;
import com.toadzip.backend.announcement.registration.dto.AdminAnnouncementImportRequest.ScheduleRequest;
import com.toadzip.backend.announcement.registration.service.AdminAnnouncementImportJson;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.announcement.repository.AnnouncementSourceFailures;
import com.toadzip.backend.announcement.schedule.domain.AnnouncementSchedule;
import com.toadzip.backend.announcement.schedule.repository.AnnouncementScheduleRepository;
import com.toadzip.backend.announcement.service.AdminAnnouncementManagementService;
import com.toadzip.backend.announcement.supply.dto.SupplySheetView;
import com.toadzip.backend.correction.apply.domain.CorrectionSelections;
import com.toadzip.backend.correction.apply.domain.CorrectionSelections.ItemChange;
import com.toadzip.backend.correction.apply.domain.CorrectionSelections.Kind;
import com.toadzip.backend.correction.apply.domain.PdfCorrection;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.Apply;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.Event;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.Preview;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.Request;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.Selection;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.Workspace;
import com.toadzip.backend.correction.apply.dto.SupplyCorrection;
import com.toadzip.backend.datachange.domain.AdminDataChange;
import com.toadzip.backend.datachange.exception.AdminDataConflictException;
import com.toadzip.backend.datachange.repository.AdminDataChangeRepository;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import jakarta.validation.Validator;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@Service
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class AnnouncementJsonCorrectionService {

    private final AnnouncementRepository announcements;
    private final AnnouncementScheduleRepository schedules;
    private final AnnouncementAttachmentRepository attachments;
    private final AdminDataChangeRepository changes;
    private final AdminAnnouncementManagementService management;
    private final SupplyCorrectionService supplies;
    private final AnnouncementHousingTypeWriter housingTypes;
    private final AdminAnnouncementImportJson importJson;
    private final List<AnnouncementSourceFailures> sourceFailures;
    private final ObjectMapper json;
    private final Validator validator;
    private final ApplicationEventPublisher events;
    private final AnnouncementHousingComplexRepository links;
    private final HousingComplexRepository complexes;
    private final AnnouncementComplexNames complexNames;
    private final Clock clock;

    public Workspace workspace(long id) {
        find(id);
        var detail = management.detail(id);
        var supply = supplies.workspace(id);
        var events = schedules.findAllByAnnouncementIdIn(List.of(id)).stream()
                .map(event -> new Event(event.getId(), scheduleData(event), event.getComplexName())).toList();
        return new Workspace(hash(List.of(detail, supply.snapshotToken(), events)), detail, supply, events);
    }

    public Preview preview(long id, Request request) {
        return prepare(id, request).preview();
    }

    @Transactional
    public Workspace apply(long id, Apply apply, String actor) {
        var announcement = announcements.findByIdForUpdate(id).orElseThrow(AnnouncementNotFoundException::new);
        var request = apply.request();
        housingTypes.lockComplexes(request.correction().sheet(), request.housingTypeValues());
        complexNames.lock(request.correction().sheet());
        var plan = prepare(id, request);
        if (!plan.preview().confirmationToken().equals(apply.confirmationToken())) {
            throw new AdminDataConflictException("변경안이나 연결 후보가 달라졌습니다. 다시 미리보기 하세요.");
        }
        if (plan.preview().unchanged()) {
            return confirmUnchanged(announcement, id, plan, request, actor);
        }
        SupplyCorrection.Apply supplyApply = plan.preview().supply() == null ? null
                : new SupplyCorrection.Apply(request.correction(), plan.preview().supply().confirmationToken());
        Map<String, Long> written = Map.of();
        if (supplyApply != null) {
            written = supplies.writeWithoutHistory(id, plan.supply(), supplyApply, actor);
        }
        // 값이 같은 주택형도 반영한 공고 게시 시각을 남겨야 더 이른 공고가 나중에 값을 되돌리지 않는다. 공고 값이 없으면 아무것도 쓰지 않는다.
        housingTypes.apply(announcement, plan.metadata().postedDate(), plan.supply(), request.housingTypeValues(), written, actor);
        if (!plan.preview().fields().isEmpty()) {
            announcement.reviseByAdmin(plan.metadata().basics(), clock.instant());
        }
        complexNames.apply(plan.renames(), id, actor);
        announcement.recordAdminChange(clock.instant());
        writeEvents(announcement, plan.preview().schedules());
        writeAttachments(announcement, plan.preview().attachments());
        if (plan.preview().publishes()) {
            publish(announcement);
        }
        announcements.flush();
        var after = workspace(id);
        // PDF 보정 한 번은 공급행·기본정보·일정 변경을 이력 한 건으로 남긴다.
        var audit = new LinkedHashMap<String, Object>(supplies.audit(after.supply(), request.correction()));
        audit.put("detail", after.detail());
        audit.put("events", after.events());
        audit.put("source", request.document().source());
        audit.put("fields", request.fields());
        if (!plan.preview().housingTypes().isEmpty()) { audit.put("housingTypes", plan.preview().housingTypes()); }
        if (!plan.renames().isEmpty()) { audit.put("complexRenames", plan.renames()); }
        var change = changes.saveAndFlush(new AdminDataChange("ANNOUNCEMENT", id, "CORRECT_FROM_PDF", actor,
                json.writeValueAsString(Map.of("detail", plan.before().detail(), "events", plan.before().events(),
                        "sheet", plan.before().supply().sheet())), json.writeValueAsString(audit)));
        if (supplyApply != null) {
            supplies.recordOperation(id, supplyApply, change.getId(), announcement.getVersion());
        }
        resolveFailures(announcement.getSourceAnnouncementIdentifier(), actor);
        return after;
    }

    /**
     * 공고문과 지금 값이 같다고 확인한 보정. 값은 쓰지 않지만 공고문으로 확인한 것은 적용과 같다: 남은 정제·보강 실패를 해결하고,
     * '변경 없음 확인' 이력을 한 건 남긴다. 그래야 같은 공고가 다시 확인 대상으로 돌아오지 않는다.
     * 확정 전 공고는 공급표가 비어 있어 같다고 확인해도 확정하지 않는다(공급정보는 계속 비어 보인다).
     */
    private Workspace confirmUnchanged(Announcement announcement, long id, Prepared plan, Request request, String actor) {
        announcement.recordAdminChange(clock.instant());
        announcements.flush();
        var after = workspace(id);
        var audit = new LinkedHashMap<String, Object>();
        audit.put("unchanged", true);
        audit.put("source", request.document().source());
        audit.put("reason", request.correction().reason().strip());
        audit.put("sourceUrl", request.correction().sourceUrl());
        changes.saveAndFlush(new AdminDataChange("ANNOUNCEMENT", id, "CONFIRM_FROM_PDF", actor,
                json.writeValueAsString(Map.of("detail", plan.before().detail())), json.writeValueAsString(audit)));
        resolveFailures(announcement.getSourceAnnouncementIdentifier(), actor);
        return after;
    }

    /** PDF 보정은 공고를 원문 기준으로 맞추므로 이 공고에 남은 정제·보강 실패를 해결한 관리자와 함께 해결로 바꾼다. */
    private void resolveFailures(String identifier, String actor) {
        if (identifier == null || identifier.isBlank()) { return; }
        sourceFailures.forEach(failures -> failures.resolveByAdmin(identifier, actor));
    }

    private Prepared prepare(long id, Request request) {
        var before = workspace(id);
        if (!before.snapshotToken().equals(request.snapshotToken())) {
            throw new AdminDataConflictException("공고·공급정보·일정·첨부 또는 원천이 바뀌었습니다. 최신값을 다시 확인하세요.");
        }
        var announcement = find(id);
        var correction = PdfCorrection.of(document(request.document()), request.publish(), announcement.isPublished());
        var fields = correction.fields().merge(request.fields(), map(before.detail().data()), map(request.document()));
        var metadata = metadata(fields.after());
        announcement.validateAdminRevision(metadata.basics());
        if (!before.supply().snapshotToken().equals(request.correction().snapshotToken())) {
            throw new AdminDataConflictException("공급정보가 바뀌었습니다. 다시 확인하세요.");
        }
        // PDF 보정은 공급표가 그대로여도 기본정보·일정 변경을 저장해야 하므로 공급표가 같으면 공급 미리보기를 비운다.
        var supplyPlan = supplies.plan(id, before.supply(), request.correction(), SupplySheetProtection.PDF);
        SupplyCorrection.Preview supply = supplyPlan.changed() ? supplies.preview(supplyPlan, request.correction()) : null;
        var eventChanges = correction.selections(Kind.SCHEDULE).changes(request.document().schedules(),
                choices(request.schedules()), this::validateSchedule, schedules.findAllByAnnouncementIdIn(List.of(id)),
                AnnouncementSchedule::getId, this::scheduleData);
        var attachmentChanges = correction.selections(Kind.ATTACHMENT).changes(request.document().attachments(),
                choices(request.attachments()), this::validate, attachments.findAllByAnnouncementIdIn(List.of(id)),
                AnnouncementAttachment::getId, this::attachmentData);
        var planned = supplyPlan.after();
        var typeWarnings = new ArrayList<String>();
        // 게시일도 이 저장에서 고칠 수 있으므로 고친 뒤의 게시일로 공고 순서를 판단한다.
        var postedDate = metadata.postedDate();
        var typeChanges = housingTypes.plan(postedDate, supplyPlan, request.housingTypeValues(), typeWarnings);
        correction.verifyPublishable(() -> complexes.findAllById(planned.housingTypes().stream()
                .map(SupplySheetView.HousingType::housingComplexId).filter(Objects::nonNull).collect(Collectors.toSet())));
        // 공고에 연결한 기존 단지의 이름을 공고의 단지명으로 맞춘다. 공고 값과 같은지 확인한 보정도 이름이 다르면 바꾼다.
        var renames = complexNames.plan(planned);
        var changes = new PdfCorrection.Changes(supply == null ? null : supply.confirmationToken(), fields.changes(),
                eventChanges, attachmentChanges, typeChanges, renames);
        // 공고문과 지금 값이 같으면 거절하지 않고 '변경 없음'으로 끝낸다. 적용도 아무것도 쓰지 않는다(사용자 결정).
        boolean unchanged = correction.unchanged(changes,
                housingTypes.advancesObservation(postedDate, supplyPlan, request.housingTypeValues()));
        var warnings = correction.warnings(before.detail().scheduleReviewed(), complexNames.warnings(renames));
        String token = hash(correction.confirmationContents(request, changes));
        return new Prepared(before, metadata, supplyPlan, renames, new Preview(token, fields.changes(), supply,
                eventChanges, attachmentChanges, typeChanges, List.copyOf(typeWarnings), warnings,
                correction.publishes(), unchanged));
    }

    private PdfCorrection.Document document(AdminAnnouncementImportRequest document) {
        List<String> unresolved = document.unresolvedFields() == null ? null : document.unresolvedFields().stream()
                .map(field -> field == null ? null : field.path()).toList();
        return new PdfCorrection.Document(document.schemaVersion(), document.source() != null, document.schedules(),
                document.attachments(), unresolved, () -> importJson.isWithinSizeLimit(importJson.serialize(document)));
    }

    /** 지금 기본정보에 고른 항목을 합친 값. 요청 DTO의 검증(필수값·길이)을 다시 본다. */
    private AdminAnnouncementUpdateRequest metadata(Map<String, Object> merged) {
        var result = json.convertValue(merged, AdminAnnouncementUpdateRequest.class);
        validate(result);
        return result;
    }

    private Map<String, Object> map(Object value) {
        return json.convertValue(value, VALUES);
    }

    private static List<CorrectionSelections.Choice> choices(List<Selection> selections) {
        return selections.stream().map(selection -> new CorrectionSelections.Choice(selection.inputIndex(),
                selection.existingId())).toList();
    }

    private void validateSchedule(ScheduleRequest value) {
        validate(value);
        AnnouncementSchedule.validatePeriod(value.startAt(), value.endAt());
    }

    private void validate(Object value) {
        var errors = validator.validate(value);
        if (!errors.isEmpty()) {
            throw new IllegalArgumentException(errors.stream().map(error -> error.getPropertyPath() + ": "
                    + error.getMessage()).sorted().collect(Collectors.joining(" / ")));
        }
    }

    /** 공개와 새 공고 알림 적재는 여기서만 함께 일어난다. 적용한 결과로 다시 확인해 미리보기와 어긋나면 저장하지 않는다. */
    private void publish(Announcement announcement) {
        var linked = links.findAllByAnnouncementId(announcement.getId()).stream()
                .map(AnnouncementHousingComplex::getHousingComplex).toList();
        if (!Announcement.confirmsComplex(linked)) {
            throw new AdminDataConflictException("단지 연결이 미리보기와 달라졌습니다. 다시 미리보기 하세요.");
        }
        announcement.publish(linked);
        events.publishEvent(new AnnouncementPublished(announcement));
    }

    private void writeEvents(Announcement announcement, List<ItemChange<ScheduleRequest>> planned) {
        var current = schedules.findAllByAnnouncement(announcement);
        int order = current.stream().mapToInt(AnnouncementSchedule::getDisplayOrder).max().orElse(-1) + 1;
        for (var change : planned) {
            var value = change.after();
            var event = eventFor(announcement, current, change, order++);
            event.reviseByAdmin(value.scheduleType(), value.name(), value.startAt(), value.endAt());
        }
    }

    private void writeAttachments(Announcement announcement, List<ItemChange<AttachmentRequest>> planned) {
        var current = attachments.findAllByAnnouncement(announcement);
        int order = current.stream().mapToInt(AnnouncementAttachment::getDisplayOrder).max().orElse(-1) + 1;
        for (var change : planned) {
            var value = change.after();
            var attachment = attachmentFor(announcement, current, change, order++);
            attachment.reviseByAdmin(value.fileName(), value.fileType(), value.fileUrl());
        }
    }

    private ScheduleRequest scheduleData(AnnouncementSchedule event) {
        return new ScheduleRequest(event.getScheduleType(), event.getName(), event.getStartAt(), event.getEndAt());
    }

    private AttachmentRequest attachmentData(AnnouncementAttachment attachment) {
        return new AttachmentRequest(attachment.getFileName(), attachment.getFileType(), attachment.getFileUrl());
    }

    private AnnouncementSchedule eventFor(Announcement announcement, List<AnnouncementSchedule> current,
            ItemChange<ScheduleRequest> change, int order) {
        if (change.existingId() != null) {
            return current.stream().filter(item -> item.getId().equals(change.existingId())).findFirst().orElseThrow();
        }
        var value = change.after();
        return schedules.save(AnnouncementSchedule.create(announcement, value.scheduleType(), value.name(),
                value.startAt(), value.endAt(), order));
    }

    private AnnouncementAttachment attachmentFor(Announcement announcement, List<AnnouncementAttachment> current,
            ItemChange<AttachmentRequest> change, int order) {
        if (change.existingId() != null) {
            return current.stream().filter(item -> item.getId().equals(change.existingId())).findFirst().orElseThrow();
        }
        var value = change.after();
        return attachments.save(AnnouncementAttachment.create(announcement, value.fileName(), value.fileType(),
                value.fileUrl(), order));
    }

    private Announcement find(long id) {
        var value = announcements.findById(id).orElseThrow(AnnouncementNotFoundException::new);
        if (value.isAdminDeleted()) { throw new AdminDataConflictException("휴지통의 공고는 복구 후 갱신하세요."); }
        return value;
    }

    private static final TypeReference<Map<String, Object>> VALUES = new TypeReference<>() { };

    private String hash(Object value) { return importJson.hash(json.writeValueAsString(value)); }
    private record Prepared(Workspace before, AdminAnnouncementUpdateRequest metadata, SupplySheetPlan supply,
            List<AnnouncementComplexNames.Rename> renames, Preview preview) { }
}
