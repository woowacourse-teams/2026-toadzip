package com.toadzip.backend.correction.apply.service;

import com.toadzip.backend.announcement.attachment.domain.AnnouncementAttachment;
import com.toadzip.backend.announcement.attachment.repository.AnnouncementAttachmentRepository;
import com.toadzip.backend.announcement.complex.domain.AnnouncementHousingComplex;
import com.toadzip.backend.announcement.complex.repository.AnnouncementHousingComplexRepository;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementPublicationType;
import com.toadzip.backend.announcement.domain.AnnouncementPublished;
import com.toadzip.backend.announcement.dto.request.AdminAnnouncementUpdateRequest;
import com.toadzip.backend.announcement.exception.AnnouncementNotFoundException;
import com.toadzip.backend.announcement.registration.dto.AdminAnnouncementImportRequest;
import com.toadzip.backend.announcement.registration.dto.AdminAnnouncementImportRequest.AttachmentRequest;
import com.toadzip.backend.announcement.registration.dto.AdminAnnouncementImportRequest.ScheduleRequest;
import com.toadzip.backend.announcement.registration.dto.AdminAnnouncementImportRequest.UnresolvedFieldRequest;
import com.toadzip.backend.announcement.registration.service.AdminAnnouncementImportJson;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.announcement.repository.AnnouncementSourceFailures;
import com.toadzip.backend.announcement.schedule.domain.AnnouncementSchedule;
import com.toadzip.backend.announcement.schedule.repository.AnnouncementScheduleRepository;
import com.toadzip.backend.announcement.service.AdminAnnouncementManagementService;
import com.toadzip.backend.announcement.supply.dto.SupplySheetView;
import com.toadzip.backend.correction.apply.domain.CorrectionDocument;
import com.toadzip.backend.correction.apply.domain.CorrectionFields;
import com.toadzip.backend.correction.apply.domain.CorrectionFields.ValueShape;
import com.toadzip.backend.correction.apply.domain.CorrectionSelections;
import com.toadzip.backend.correction.apply.domain.CorrectionSelections.Kind;
import com.toadzip.backend.correction.apply.domain.CorrectionWarnings;
import com.toadzip.backend.correction.apply.domain.SchedulePeriodRule;
import com.toadzip.backend.correction.apply.domain.UnchangedCorrection;
import com.toadzip.backend.correction.apply.domain.UnresolvedPaths;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.Apply;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.AttachmentChange;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.Change;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.Event;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.EventChange;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.Preview;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.Request;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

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
        // 값이 같은 주택형도 반영한 공고 게시 시각을 남겨야 더 이른 공고가 나중에 값을 되돌리지 않는다.
        if (!request.housingTypeValues().isEmpty()) {
            housingTypes.apply(announcement, plan.metadata().postedDate(), plan.supply(), request.housingTypeValues(), written, actor);
        }
        if (!plan.preview().fields().isEmpty()) {
            announcement.reviseByAdmin(incoming(announcement, plan.metadata()), clock.instant());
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
        validateDocument(request.document());
        var unresolved = unresolvedPaths(request.document());
        var fieldChanges = new ArrayList<Change>();
        var metadata = metadata(before.detail().data(), request, new CorrectionFields(unresolved), fieldChanges);
        find(id).validateAdminRevision(incoming(find(id), metadata));
        if (!before.supply().snapshotToken().equals(request.correction().snapshotToken())) {
            throw new AdminDataConflictException("공급정보가 바뀌었습니다. 다시 확인하세요.");
        }
        // PDF 보정은 공급표가 그대로여도 기본정보·일정 변경을 저장해야 하므로 공급표가 같으면 공급 미리보기를 비운다.
        var supplyPlan = supplies.plan(id, before.supply(), request.correction(), SupplySheetProtection.PDF);
        SupplyCorrection.Preview supply = supplyPlan.changed() ? supplies.preview(supplyPlan, request.correction()) : null;
        var eventChanges = eventChanges(id, request, unresolved);
        var attachmentChanges = attachmentChanges(id, request, unresolved);
        var planned = supplyPlan.after();
        var typeWarnings = new ArrayList<String>();
        // 게시일도 이 저장에서 고칠 수 있으므로 고친 뒤의 게시일로 공고 순서를 판단한다.
        var postedDate = metadata.postedDate();
        var typeChanges = housingTypes.plan(postedDate, supplyPlan, request.housingTypeValues(), typeWarnings);
        boolean publishes = request.publish() && !find(id).isPublished();
        if (publishes) {
            verifyLinkedToComplex(planned);
        }
        // 공고문과 지금 값이 같으면 거절하지 않고 '변경 없음'으로 끝낸다. 적용도 아무것도 쓰지 않는다(사용자 결정).
        // 공고에 연결한 기존 단지의 이름을 공고의 단지명으로 맞춘다. 공고 값과 같은지 확인한 보정도 이름이 다르면 바꾼다.
        var renames = complexNames.plan(planned);
        boolean unchanged = UnchangedCorrection.isUnchanged(publishes, supply != null,
                List.of(fieldChanges, eventChanges, attachmentChanges, typeChanges, renames),
                () -> housingTypes.advancesObservation(postedDate, supplyPlan, request.housingTypeValues()));
        var warnings = CorrectionWarnings.of(find(id).isPublished(), publishes, before.detail().scheduleReviewed(),
                complexNames.warnings(renames), unresolved);
        String supplyToken = "";
        if (supply != null) { supplyToken = supply.confirmationToken(); }
        String token = hash(List.of(request, fieldChanges, eventChanges, attachmentChanges, supplyToken, typeChanges,
                publishes, renames));
        return new Prepared(before, metadata, supplyPlan, renames, new Preview(token, fieldChanges, supply,
                eventChanges, attachmentChanges, typeChanges, List.copyOf(typeWarnings), warnings, publishes, unchanged));
    }

    private void validateDocument(AdminAnnouncementImportRequest document) {
        new CorrectionDocument(document.schemaVersion(), document.source() != null, count(document.schedules()),
                count(document.attachments()), count(document.unresolvedFields()))
                .verify(() -> importJson.isWithinSizeLimit(importJson.serialize(document)));
    }

    private static int count(List<?> values) {
        if (values == null) { return 0; }
        return values.size();
    }

    private static UnresolvedPaths unresolvedPaths(AdminAnnouncementImportRequest document) {
        if (document.unresolvedFields() == null) { return new UnresolvedPaths(List.of()); }
        return new UnresolvedPaths(document.unresolvedFields().stream()
                .map(AnnouncementJsonCorrectionService::pathOf).toList());
    }

    private static String pathOf(UnresolvedFieldRequest field) {
        if (field == null) { return null; }
        return field.path();
    }

    private AdminAnnouncementUpdateRequest metadata(AdminAnnouncementUpdateRequest current, Request request,
            CorrectionFields fields, List<Change> differences) {
        var after = (ObjectNode) json.valueToTree(current);
        var document = json.valueToTree(request.document());
        for (String field : request.fields()) {
            var value = at(document, fields.inputPath(field));
            fields.verifyReadable(field, shape(value));
            var previous = at(after, field);
            if (!previous.equals(value)) { differences.add(new Change(field, previous, value)); }
            put(after, field, value);
        }
        var result = json.treeToValue(after, AdminAnnouncementUpdateRequest.class);
        validate(result);
        return result;
    }

    private static ValueShape shape(JsonNode value) {
        if (value.isMissingNode() || value.isNull()) { return ValueShape.MISSING; }
        if (value.isArray()) { return ValueShape.LIST; }
        if (value.isValueNode()) { return ValueShape.SINGLE; }
        return ValueShape.OBJECT;
    }

    private JsonNode at(JsonNode node, String path) {
        for (var key : path.split("\\.")) { node = node.path(key); }
        return node;
    }

    private void put(ObjectNode root, String path, JsonNode value) {
        var parts = path.split("\\.");
        if (parts.length == 1) { root.set(path, value); return; }
        var child = root.get(parts[0]);
        if (!(child instanceof ObjectNode)) { child = root.putObject(parts[0]); }
        ((ObjectNode) child).set(parts[1], value);
    }

    private List<EventChange> eventChanges(long id, Request request, UnresolvedPaths unresolved) {
        var known = schedules.findAllByAnnouncementIdIn(List.of(id));
        var selections = new CorrectionSelections(Kind.SCHEDULE, unresolved);
        var result = new ArrayList<EventChange>();
        for (var selection : request.schedules()) {
            var value = selections.input(request.document().schedules(), selection.inputIndex());
            validate(value);
            SchedulePeriodRule.verify(value.startAt(), value.endAt());
            ScheduleRequest previous = null;
            if (selection.existingId() != null) {
                previous = scheduleData(selections.existing(known, AnnouncementSchedule::getId, selection.existingId()));
            }
            if (!value.equals(previous)) { result.add(new EventChange(selection.inputIndex(), selection.existingId(), previous, value)); }
        }
        return result;
    }

    private List<AttachmentChange> attachmentChanges(long id, Request request, UnresolvedPaths unresolved) {
        var known = attachments.findAllByAnnouncementIdIn(List.of(id));
        var selections = new CorrectionSelections(Kind.ATTACHMENT, unresolved);
        var result = new ArrayList<AttachmentChange>();
        for (var selection : request.attachments()) {
            var value = selections.input(request.document().attachments(), selection.inputIndex());
            validate(value);
            AttachmentRequest previous = null;
            if (selection.existingId() != null) {
                var old = selections.existing(known, AnnouncementAttachment::getId, selection.existingId());
                previous = new AttachmentRequest(old.getFileName(), old.getFileType(), old.getFileUrl());
            }
            if (!value.equals(previous)) { result.add(new AttachmentChange(selection.inputIndex(), selection.existingId(), previous, value)); }
        }
        return result;
    }

    private void validate(Object value) {
        var errors = validator.validate(value);
        if (!errors.isEmpty()) {
            throw new IllegalArgumentException(errors.stream().map(error -> error.getPropertyPath() + ": "
                    + error.getMessage()).sorted().collect(Collectors.joining(" / ")));
        }
    }

    private Announcement incoming(Announcement stored, AdminAnnouncementUpdateRequest request) {
        return Announcement.create(stored.getSourceAnnouncementIdentifier(), null, null, request.name(),
                AnnouncementPublicationType.ORIGINAL, request.rentalType(), request.recruitmentType(), request.agencyCode(),
                request.postedDate(), request.applicationStartDate(), request.applicationEndDate(),
                request.winnerAnnouncementDate(), request.originalUrl(), null, 0, request.places());
    }

    /** 남는 주택형이 이을 단지로 공개 조건({@link Announcement#confirmsComplex})을 미리 본다. */
    private void verifyLinkedToComplex(SupplySheetView planned) {
        var complexIds = planned.housingTypes().stream().map(SupplySheetView.HousingType::housingComplexId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (!Announcement.confirmsComplex(complexes.findAllById(complexIds))) {
            throw new IllegalArgumentException("공개하려면 주택형을 삭제되지 않은 단지에 연결해야 합니다.");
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

    private void writeEvents(Announcement announcement, List<EventChange> planned) {
        var current = schedules.findAllByAnnouncement(announcement);
        int order = current.stream().mapToInt(AnnouncementSchedule::getDisplayOrder).max().orElse(-1) + 1;
        for (var change : planned) {
            var value = change.after();
            var event = eventFor(announcement, current, change, order++);
            event.reviseByAdmin(value.scheduleType(), value.name(), value.startAt(), value.endAt());
        }
    }

    private void writeAttachments(Announcement announcement, List<AttachmentChange> planned) {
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

    private AnnouncementSchedule eventFor(Announcement announcement, List<AnnouncementSchedule> current,
            EventChange change, int order) {
        if (change.existingId() != null) {
            return current.stream().filter(item -> item.getId().equals(change.existingId())).findFirst().orElseThrow();
        }
        var value = change.after();
        return schedules.save(AnnouncementSchedule.create(announcement, value.scheduleType(), value.name(),
                value.startAt(), value.endAt(), order));
    }

    private AnnouncementAttachment attachmentFor(Announcement announcement, List<AnnouncementAttachment> current,
            AttachmentChange change, int order) {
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

    private String hash(Object value) { return importJson.hash(json.writeValueAsString(value)); }
    private record Prepared(Workspace before, AdminAnnouncementUpdateRequest metadata, SupplySheetPlan supply,
            List<AnnouncementComplexNames.Rename> renames, Preview preview) { }
}
