package com.toadzip.backend.announcement.domain;

import static jakarta.persistence.FetchType.LAZY;
import static lombok.AccessLevel.NONE;
import static lombok.AccessLevel.PROTECTED;

import com.toadzip.backend.announcement.persistence.AnnouncementPublicationTypeConverter;
import com.toadzip.backend.announcement.persistence.RecruitmentTypeConverter;
import com.toadzip.backend.global.persistence.LegacyEnumVarcharJdbcType;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.AgencyCodeConverter;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.housing.domain.RentalTypeConverter;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.GeneratedColumn;
import org.hibernate.annotations.JdbcType;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

@Getter
@Entity
@Table(
        name = "announcements",
        indexes = @Index(name = "idx_announcements_posted_date_id", columnList = "posted_date,id"),
        uniqueConstraints = @UniqueConstraint(
                name = "uk_announcement_source_identifier",
                columnNames = "source_announcement_identifier"
        )
)
@NoArgsConstructor(access = PROTECTED)
@EntityListeners(AuditingEntityListener.class)
public class Announcement {

    @CreatedDate
    @Column(updatable = false)
    @ColumnDefault("CURRENT_TIMESTAMP")
    private Instant createdAt;

    @Version
    @ColumnDefault("0")
    private long version;

    /** 수명주기. 관리자 등록 공고는 확정·공개로 만들고, 기관 원천 공고는 미확정으로 들어온다. */
    @Enumerated(EnumType.STRING)
    @ColumnDefault("'CONFIRMED'")
    @Column(name = "lifecycle_state", nullable = false, length = 20)
    private AnnouncementLifecycle lifecycle = AnnouncementLifecycle.CONFIRMED;

    /**
     * 네이티브 조회가 읽는 공개 상태 칸. DB가 수명주기에서 계산해 넣으므로 엔티티는 쓰지도 읽지도 않고, 값은 {@link #getReleaseStatus()}가
     * 수명주기에서 바로 계산한다. 엔티티에서 스키마를 만드는 테스트도 같은 계산 칸을 갖게 여기 둔다.
     */
    @GeneratedColumn("CASE WHEN lifecycle_state = 'CONFIRMED' THEN 'PUBLISHED' ELSE 'UNCONFIRMED' END")
    @Column(name = "release_status", length = 20)
    @Getter(NONE)
    private String releaseStatusColumn;

    /** 휴지통. 수명주기 위에 덮는 표시라 상태를 바꾸지 않고, 그동안 기관 원천은 이 공고를 바꾸지 않는다. */
    @Column(nullable = false)
    @ColumnDefault("false")
    private boolean adminDeleted;

    @Embedded
    @Getter(NONE)
    private AdminCorrection adminCorrection = AdminCorrection.none();

    @Embedded
    @Getter(NONE)
    private SourceObservation sourceObservation = SourceObservation.none();

    @Column(length = 2000)
    private String revisionEvidenceUrl;

    @Embedded
    @Getter(NONE)
    private FollowedSource followedSource;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String sourceAnnouncementIdentifier;

    private String previousSourceAnnouncementIdentifier;

    @OneToOne(fetch = LAZY)
    @JoinColumn(name = "previous_announcement_id", unique = true)
    private Announcement previousAnnouncement;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    @Convert(converter = AnnouncementPublicationTypeConverter.class)
    @JdbcType(LegacyEnumVarcharJdbcType.class)
    private AnnouncementPublicationType status;

    @Convert(converter = RentalTypeConverter.class)
    @JdbcType(LegacyEnumVarcharJdbcType.class)
    private RentalType supplyType;

    @Convert(converter = RecruitmentTypeConverter.class)
    @JdbcType(LegacyEnumVarcharJdbcType.class)
    private RecruitmentType recruitmentType;

    @Column(nullable = false)
    @Convert(converter = AgencyCodeConverter.class)
    @JdbcType(LegacyEnumVarcharJdbcType.class)
    private AgencyCode provider;

    @Column(nullable = false)
    private LocalDate postedDate;

    /** 세 칸이 모두 비면 JPA가 null로 읽는다. {@link #schedule()}로 읽는다. */
    @Embedded
    @Getter(NONE)
    private ApplicationSchedule applicationSchedule = ApplicationSchedule.empty();

    @Column(nullable = false)
    private String originalUrl;

    private String correctionCancellationReason;

    @Column(nullable = false, updatable = false)
    private long viewCount;

    @Column(precision = 12, scale = 4)
    private BigDecimal actualCompetitionRate;

    @Column(precision = 12, scale = 4)
    private BigDecimal predictedCompetitionRate;

    /** 접수처는 여러 곳일 수 있다(인터넷 접수와 현장 접수처 여러 곳). 순서는 공고문에 적힌 순서다. */
    @ElementCollection
    @CollectionTable(name = "announcement_reception_places", joinColumns = @JoinColumn(name = "announcement_id"))
    @OrderColumn(name = "display_order")
    private List<ReceptionPlace> receptionPlaces = new ArrayList<>();

    private Announcement(
            String sourceAnnouncementIdentifier,
            String previousSourceAnnouncementIdentifier,
            Announcement previousAnnouncement,
            String name,
            AnnouncementPublicationType status,
            RentalType supplyType,
            RecruitmentType recruitmentType,
            AgencyCode provider,
            LocalDate postedDate,
            LocalDate applicationStartDate,
            LocalDate applicationEndDate,
            LocalDate winnerAnnouncementDate,
            String originalUrl,
            String correctionCancellationReason,
            long viewCount,
            BigDecimal actualCompetitionRate,
            BigDecimal predictedCompetitionRate,
            List<ReceptionPlace> receptionPlaces
    ) {
        validateNotBlank(sourceAnnouncementIdentifier, "원천 공고 식별자");
        SourceKey.parse(sourceAnnouncementIdentifier);
        validateNotBlank(name, "공고명");
        validateRequired(status, "공고 상태");
        validateRevisionLink(status, previousAnnouncement);
        validateRequired(supplyType, "공급유형");
        validateRequired(recruitmentType, "모집유형");
        validateRequired(provider, "공급기관");
        validateRequired(postedDate, "게시일");
        ApplicationSchedule schedule = ApplicationSchedule.complete(applicationStartDate, applicationEndDate,
                winnerAnnouncementDate);
        validateNotBlank(originalUrl, "원문 URL");
        validateNonNegative(viewCount, "조회수");
        validateNonNegativeIfPresent(actualCompetitionRate, "실제 경쟁률");
        validateNonNegativeIfPresent(predictedCompetitionRate, "예상 경쟁률");
        this.sourceAnnouncementIdentifier = sourceAnnouncementIdentifier;
        this.followedSource = FollowedSource.of(SourceKey.parse(sourceAnnouncementIdentifier));
        this.previousSourceAnnouncementIdentifier = previousSourceAnnouncementIdentifier;
        this.previousAnnouncement = previousAnnouncement;
        this.name = name;
        this.status = status;
        this.supplyType = supplyType;
        this.recruitmentType = recruitmentType;
        this.provider = provider;
        this.postedDate = postedDate;
        this.applicationSchedule = schedule;
        this.originalUrl = originalUrl;
        this.correctionCancellationReason = correctionCancellationReason;
        this.viewCount = viewCount;
        this.actualCompetitionRate = actualCompetitionRate;
        this.predictedCompetitionRate = predictedCompetitionRate;
        this.receptionPlaces = receptionPlaces == null ? new ArrayList<>() : new ArrayList<>(receptionPlaces);
    }

    /** 접수처 목록(공고문 순서). 바꾸려면 {@link #reviseByAdmin}을 쓴다. */
    public List<ReceptionPlace> getReceptionPlaces() {
        return List.copyOf(receptionPlaces);
    }

    public static Announcement create(
            String sourceAnnouncementIdentifier,
            String previousSourceAnnouncementIdentifier,
            Announcement previousAnnouncement,
            String name,
            AnnouncementPublicationType status,
            RentalType supplyType,
            RecruitmentType recruitmentType,
            AgencyCode provider,
            LocalDate postedDate,
            LocalDate applicationStartDate,
            LocalDate applicationEndDate,
            LocalDate winnerAnnouncementDate,
            String originalUrl,
            String correctionCancellationReason,
            long viewCount,
            List<ReceptionPlace> receptionPlaces
    ) {
        return new Announcement(
                sourceAnnouncementIdentifier,
                previousSourceAnnouncementIdentifier,
                previousAnnouncement,
                name,
                status,
                supplyType,
                recruitmentType,
                provider,
                postedDate,
                applicationStartDate,
                applicationEndDate,
                winnerAnnouncementDate,
                originalUrl,
                correctionCancellationReason,
                viewCount,
                null,
                null,
                receptionPlaces
        );
    }

    /**
     * 원천에서 식별값만 읽은 공고를 미확정으로 만든다. 사용자에게 보이지 않고, 관리자가 PDF 보정에서 단지를 확인하고 필수값을 채워 공개를
     * 요청하거나 자동 공개가 공고문으로 값을 정하면 공개된다.
     */
    public static Announcement createUnconfirmed(String sourceAnnouncementIdentifier, String name, AgencyCode provider,
            LocalDate postedDate, String originalUrl) {
        Announcement announcement = new Announcement();
        validateNotBlank(sourceAnnouncementIdentifier, "원천 공고 식별자");
        SourceKey key = SourceKey.parse(sourceAnnouncementIdentifier);
        validateNotBlank(name, "공고명");
        validateRequired(provider, "공급기관");
        validateRequired(postedDate, "게시일");
        validateNotBlank(originalUrl, "원문 URL");
        announcement.sourceAnnouncementIdentifier = sourceAnnouncementIdentifier;
        announcement.followedSource = FollowedSource.of(key);
        announcement.name = name;
        announcement.status = AnnouncementPublicationType.ORIGINAL;
        announcement.provider = provider;
        announcement.postedDate = postedDate;
        announcement.originalUrl = originalUrl;
        announcement.lifecycle = AnnouncementLifecycle.UNCONFIRMED;
        return announcement;
    }

    /** 기관 원천으로 새 공고를 미확정으로 만들고 원천 값을 채운다. 기관과 관계없이 같은 규칙이고, 처음 만든 원천을 따른다. */
    public static Announcement createFromSource(SourceKey key, AgencyCode provider,
            AgencyAnnouncementSnapshot source) {
        Announcement announcement = createUnconfirmed(key.value(), source.name(), provider, source.postedDate(),
                source.originalUrl());
        announcement.observeSource(source, false);
        return announcement;
    }

    /**
     * 관리자가 등록한 공고. 등록은 공고 공급표(정본)를 쓰므로 확정·공개 상태로 만든다. 저장 전에 확정해 등록 직후 버전이 0으로 남는다.
     */
    public static Announcement register(String sourceAnnouncementIdentifier, AnnouncementBasics basics, Instant now) {
        Announcement announcement = create(sourceAnnouncementIdentifier, null, null, basics.name(),
                AnnouncementPublicationType.ORIGINAL, basics.supplyType(), basics.recruitmentType(), basics.provider(),
                basics.postedDate(), basics.applicationStartDate(), basics.applicationEndDate(),
                basics.winnerAnnouncementDate(), basics.originalUrl(), null, 0, basics.receptionPlaces());
        announcement.confirmSupply(now);
        return announcement;
    }

    // ---- 공고 자체: 수명주기와 공개 ----

    public boolean isPublished() {
        return lifecycle.isPublic();
    }

    /** 원천 값을 따르는 상태인지. 따르지 않는 공고는 원천이 공고 값과 그에 딸린 행(일정 등)을 덮지 않고 다르면 원천 확인을 켠다. */
    public boolean followsSource() {
        return lifecycle.followsSource();
    }

    /** 저장소의 공개 상태 칸(`release_status`)과 같은 값. 수명주기에서 계산한다. */
    public AnnouncementReleaseStatus getReleaseStatus() {
        return lifecycle.releaseStatus();
    }

    /** 공개 공고가 반드시 가져야 하는 접수·발표 일정과 공급·모집유형을 모두 가졌는지 본다. */
    private boolean hasPublishRequirements() {
        return schedule().isComplete() && supplyType != null && recruitmentType != null;
    }

    /**
     * 공개는 관리자가 단지를 확인했다는 뜻이라 휴지통이 아닌 단지가 하나는 이어져 있어야 한다. 보정 미리보기는 이을 단지로, 공개는 이은
     * 단지로 같은 판단을 한다.
     */
    public static boolean confirmsComplex(Collection<HousingComplex> linkedComplexes) {
        return linkedComplexes.stream().anyMatch(complex -> !complex.isAdminDeleted());
    }

    /** 단지를 확인한 공고를 공개한다. 공개는 곧 확정이다. 이번에 공개됐으면 true다. */
    public boolean publish(Collection<HousingComplex> linkedComplexes) {
        if (isPublished()) {
            return false;
        }
        if (!hasPublishRequirements()) {
            throw new IllegalStateException("접수·발표 일정과 공급·모집유형을 모두 채운 뒤 공개할 수 있습니다.");
        }
        if (!confirmsComplex(linkedComplexes)) {
            throw new IllegalStateException("공개하려면 주택형을 삭제되지 않은 단지에 연결해야 합니다.");
        }
        lifecycle = lifecycle.published();
        return true;
    }

    public SourceKey sourceKey() {
        return SourceKey.parse(sourceAnnouncementIdentifier);
    }

    /** 지금 따르는 원천. */
    public SourceKey followedSource() {
        return followedSource.key();
    }

    /** 이전 공고가 따르던 원천. 이전 공고를 잇지 않았으면 null이다. */
    public SourceKey previousFollowedSource() {
        return followedSource.previousKey();
    }

    public LocalDate getApplicationStartDate() {
        return schedule().getApplicationStartDate();
    }

    public LocalDate getApplicationEndDate() {
        return schedule().getApplicationEndDate();
    }

    public LocalDate getWinnerAnnouncementDate() {
        return schedule().getWinnerAnnouncementDate();
    }

    /** 세 날짜가 모두 빈 공고는 JPA가 일정을 null로 읽으므로 빈 일정으로 바꿔 둔다. */
    private ApplicationSchedule schedule() {
        if (applicationSchedule == null) {
            applicationSchedule = ApplicationSchedule.empty();
        }
        return applicationSchedule;
    }

    /** 공고 값의 출처. 처음 만든 원천과 관계없이 지금 따르는 원천이다. */
    public String origin() {
        return followedSource().origin();
    }

    /**
     * 이전 공고를 따라 올라가다 ancestor를 만나면 참이다. 이런 공고를 ancestor의 이전 공고로 고르면 서로를 가리키는 순환이 된다.
     * 이전 공고는 지연 로딩 프록시라 식별자로 비교하고, 이미 저장된 순환이 있어도 끝나도록 지나온 공고를 기억한다.
     */
    public boolean descendsFrom(Announcement ancestor) {
        Set<Long> visited = new HashSet<>();
        for (Announcement current = previousAnnouncement; current != null && visited.add(current.getId());
                current = current.getPreviousAnnouncement()) {
            if (current.getId().equals(ancestor.getId())) {
                return true;
            }
        }
        return false;
    }

    public void moveToTrash(Instant now) {
        adminDeleted = true;
        adminCorrection.recordAdminChange(now);
    }

    public void restore(Instant now) {
        adminDeleted = false;
        adminCorrection.recordAdminChange(now);
    }

    // ---- 정제: 원천 관찰 ----

    public boolean isSourceReviewRequired() {
        return sourceObservation.isReviewRequired();
    }

    /**
     * 기관 원천 값을 관찰한다. 규칙은 기관마다 같다. 휴지통 공고는 바꾸지 않는다. 원천을 따르는 상태(미확정)면 원천이 알려 준 기본정보·유형을
     * 따르고, 일정을 주는 원천이면 일정 전체를 따른다(못 읽은 값은 비운다). 관리자가 일정을 확인했으면 일정은 지키고 다르면 원천 검토로 알린다.
     * 확정 상태면 덮지 않고 원천이 알려 준 값이 다르면 원천 검토로 알린다. 정정 사유는 상태와 관계없이 관리자가 고치지 않고 정정 증빙으로 정하지
     * 않았으면 원천을 따른다. 원천이 공고에 딸린 행(일정 행 등)도 주는 기관이면 정제가 그 행을 먼저 맞추고, 원천을 따르지 않는 공고가 지키는
     * 행이 원천과 달랐으면(keptRowsDiffer) 원천 검토로 알린다. 마지막에 원천 지문을 남겨, 관리자나 자동 공개가 확인한 원천과 같으면 원천 검토
     * 표시를 다시 끈다. 값을 바꿨으면 true다(정정 사유는 세지 않는다).
     */
    public boolean observeSource(AgencyAnnouncementSnapshot source, boolean keptRowsDiffer) {
        if (adminDeleted) {
            return false;
        }
        if (keptRowsDiffer) {
            sourceObservation.requireReview();
        }
        boolean changed = followSource(source);
        sourceObservation.observe(source.fingerprintValues());
        return changed;
    }

    private boolean followSource(AgencyAnnouncementSnapshot source) {
        followCorrectionReason(source.correctionReason());
        Set<BasicInfoField> differing = differingKnownBasicInfo(source);
        boolean scheduleDiffers = source.schedule() != null && schedule().differsFromKnown(source.schedule());
        if (!followsSource()) {
            if (!differing.isEmpty() || scheduleDiffers) {
                sourceObservation.requireReview();
            }
            return false;
        }
        differing.forEach(field -> field.follow(this, source));
        boolean scheduleChanged = followSchedule(source.schedule(), scheduleDiffers);
        return scheduleChanged || !differing.isEmpty();
    }

    /** 원천이 알려 준(null·빈 값이 아닌) 기본정보 가운데 지금 값과 다른 칸. 원천이 모르는 값은 사람이 정한 값과 다르다고 보지 않는다. */
    private Set<BasicInfoField> differingKnownBasicInfo(AgencyAnnouncementSnapshot source) {
        Set<BasicInfoField> differing = EnumSet.noneOf(BasicInfoField.class);
        for (BasicInfoField field : BasicInfoField.values()) {
            if (field.differs(this, source)) {
                differing.add(field);
            }
        }
        return differing;
    }

    /** 일정을 주는 원천이면 일정을 묶음째 따른다. 관리자가 확인한 일정은 지키고 원천이 알려 준 날짜가 다르면 원천 확인을 켠다. */
    private boolean followSchedule(AgencyAnnouncementSnapshot.Schedule source, boolean differsFromKnown) {
        if (source == null) {
            return false;
        }
        if (adminCorrection.protectsSchedule()) {
            if (differsFromKnown) {
                sourceObservation.requireReview();
            }
            return false;
        }
        return schedule().follow(source);
    }

    /** 원천이 주는 기본정보 칸. 칸마다 원천이 그 값을 알려 줬는지, 지금 값과 다른지, 따를 때 어떻게 바꾸는지를 한곳에 둔다. */
    private enum BasicInfoField {
        NAME {
            boolean differs(Announcement announcement, AgencyAnnouncementSnapshot source) {
                return known(source.name()) && !source.name().equals(announcement.name);
            }

            void follow(Announcement announcement, AgencyAnnouncementSnapshot source) {
                announcement.name = source.name();
            }
        },
        POSTED_DATE {
            boolean differs(Announcement announcement, AgencyAnnouncementSnapshot source) {
                return source.postedDate() != null && !source.postedDate().equals(announcement.postedDate);
            }

            void follow(Announcement announcement, AgencyAnnouncementSnapshot source) {
                announcement.postedDate = source.postedDate();
            }
        },
        ORIGINAL_URL {
            boolean differs(Announcement announcement, AgencyAnnouncementSnapshot source) {
                return known(source.originalUrl()) && !source.originalUrl().equals(announcement.originalUrl);
            }

            void follow(Announcement announcement, AgencyAnnouncementSnapshot source) {
                announcement.originalUrl = source.originalUrl();
            }
        },
        SUPPLY_TYPE {
            boolean differs(Announcement announcement, AgencyAnnouncementSnapshot source) {
                return source.supplyType() != null && source.supplyType() != announcement.supplyType;
            }

            void follow(Announcement announcement, AgencyAnnouncementSnapshot source) {
                announcement.supplyType = source.supplyType();
            }
        },
        RECRUITMENT_TYPE {
            boolean differs(Announcement announcement, AgencyAnnouncementSnapshot source) {
                return source.recruitmentType() != null && source.recruitmentType() != announcement.recruitmentType;
            }

            void follow(Announcement announcement, AgencyAnnouncementSnapshot source) {
                announcement.recruitmentType = source.recruitmentType();
            }
        };

        abstract boolean differs(Announcement announcement, AgencyAnnouncementSnapshot source);

        abstract void follow(Announcement announcement, AgencyAnnouncementSnapshot source);
    }

    private static boolean known(String value) {
        return value != null && !value.isBlank();
    }

    /** 관리자가 고칠 수 없는 정정 사유는 관리자가 기본정보를 고치지 않고 정정 증빙으로 정하지 않았으면 원천이 준 값을 따른다. */
    private void followCorrectionReason(String sourceCorrectionReason) {
        if (sourceCorrectionReason == null || !adminCorrection.followsSourceCorrectionReason()
                || revisionEvidenceUrl != null) {
            return;
        }
        correctionCancellationReason = sourceCorrectionReason;
    }

    /**
     * 기관 원천에는 정정·취소공고와 원공고를 잇는 값이 없어 정제가 공고명으로 찾은 원공고에 잇는다. 이미 이어졌거나 관리자가 기본정보를
     * 고쳤거나 휴지통인 공고는 바꾸지 않는다. 이전 공고가 따르던 원천을 함께 남긴다.
     */
    public boolean linkRevision(Announcement previous, AnnouncementPublicationType revisionType) {
        if (revisionType == AnnouncementPublicationType.ORIGINAL || previous == null || previous == this) {
            throw new IllegalArgumentException("정정·취소공고는 다른 이전 공고에만 이을 수 있습니다.");
        }
        if (previousAnnouncement != null || !adminCorrection.allowsAutoRevisionLink() || adminDeleted) {
            return false;
        }
        if (previous.descendsFrom(this)) {
            throw new IllegalArgumentException("이 공고를 거쳐 이어진 공고를 이전 공고로 이으면 순환이 됩니다.");
        }
        status = revisionType;
        previousAnnouncement = previous;
        previousSourceAnnouncementIdentifier = previous.getSourceAnnouncementIdentifier();
        followedSource.recordPrevious(previous.followedSource());
        return true;
    }

    // ---- 보정: 관리자·공고문 확정 ----

    public boolean isAdminModified() {
        return adminCorrection.isAdminModified();
    }

    public Instant getAdminUpdatedAt() {
        return adminCorrection.getAdminUpdatedAt();
    }

    public boolean isApplicationScheduleReviewed() {
        return adminCorrection.isApplicationScheduleReviewed();
    }

    public Instant getSupplyConfirmedAt() {
        return adminCorrection.getSupplyConfirmedAt();
    }

    public boolean isSupplyConfirmed() {
        return adminCorrection.isSupplyConfirmed();
    }

    /** 공고 공급표(정본)가 쓰였음을 남긴다. 정본을 쓴 공고는 확정 상태가 된다. 이미 확정한 공고는 처음 확정한 시각을 지킨다. */
    public void confirmSupply(Instant now) {
        adminCorrection.confirmSupply(now);
        lifecycle = lifecycle.confirmed();
    }

    /** 관리자가 단지·순위별 접수 일정을 확인해 접수 기간을 정했다. 확인한 기간은 원천과 관리자 기본정보 수정이 바꾸지 않는다. */
    public void confirmApplicationPeriod(LocalDate start, LocalDate end, Instant now) {
        schedule().confirmPeriod(start, end);
        adminCorrection.confirmApplicationSchedule();
        adminCorrection.recordAdminChange(now);
    }

    /**
     * 공식 근거로 이 공고가 previous의 정정공고이고, 두 공고가 각각 previousSource·correctedSource 원천 공고를 따른다고 확인한다. 확인한
     * 원천은 정제가 다른 원천으로 바꾸지 않는다.
     */
    public void confirmSourceRevision(Announcement previous, SourceKey previousSource, SourceKey correctedSource,
            String evidenceUrl, String reason) {
        if (previous == null || previous == this || previousSource == null || correctedSource == null
                || previousSource.equals(correctedSource) || evidenceUrl == null || evidenceUrl.isBlank()) {
            throw new IllegalArgumentException("정정 공고 연결과 공식 근거가 필요합니다.");
        }
        previous.followedSource.confirm(previousSource);
        followedSource.confirm(correctedSource);
        previousAnnouncement = previous;
        previousSourceAnnouncementIdentifier = previous.getSourceAnnouncementIdentifier();
        followedSource.recordPrevious(previousSource);
        revisionEvidenceUrl = evidenceUrl;
        correctionCancellationReason = reason;
        status = AnnouncementPublicationType.CORRECTION;
    }

    /**
     * 관리자가 원천 변경을 확인했다. 지금 원천 값과의 차이는 원천이 다시 바뀔 때까지 알리지 않는다. 확인할 원천 변경이 없거나 휴지통
     * 공고면 거절한다.
     */
    public void acknowledgeSourceReview(Instant now) {
        if (adminDeleted) {
            throw new IllegalStateException("휴지통에서 복구한 뒤 확인해 주세요.");
        }
        sourceObservation.acknowledge();
        adminCorrection.recordAdminChange(now);
    }

    /**
     * 자동 공개가 공고문으로 값을 정했다. 그때 기관 값과 달라진 것(공고문 날짜로 바꾼 접수·발표일)은 공고문으로 확인한 차이라, 기관
     * 원천이 다시 바뀔 때까지 원천 검토로 알리지 않는다.
     */
    public void acknowledgeSourceAsOfNotice() {
        sourceObservation.acknowledgeAsOfNotice();
    }

    /**
     * 관리자가 공고를 보고 저장했다(공급정보, 공고문 확인, 접수 일정). 저장 시각만 남기고 확정하지 않는다. 공급 확정은 공급표 쓰기
     * ({@link #confirmSupply})가, 기본정보 확정은 {@link #reviseByAdmin}이 한다. 공급표를 쓰지 않은 확인으로 확정하면 공고문으로 확인한
     * 공급이 없는데도 확정된 공고가 된다.
     */
    public void recordAdminChange(Instant now) {
        adminCorrection.recordAdminChange(now);
    }

    /** 관리자 기본정보 수정을 받을 수 있는지 본다. 미리보기가 값을 바꾸지 않고 같은 거절을 먼저 보일 때도 쓴다. */
    public void validateAdminRevision(AnnouncementBasics incoming) {
        if (adminDeleted) {
            throw new IllegalArgumentException("휴지통에서 복구한 뒤 수정해 주세요.");
        }
        if (followedSource.isConfirmed() && incoming.provider() != provider) {
            throw new IllegalArgumentException("원천 확인된 공고의 공급기관은 변경할 수 없습니다.");
        }
        if (adminCorrection.protectsSchedule() && !schedule().samePeriodAs(incoming.schedule())) {
            throw new IllegalArgumentException("검증된 접수 일정은 일정 관리에서 수정해 주세요.");
        }
    }

    /**
     * 관리자 보정 값으로 기본정보를 바꾼다. 고친 공고는 확정 상태가 되어 원천이 더는 덮지 않는다. 미확정 공고의 공개는 단지를 확인한 PDF
     * 보정에서 {@link #publish}로 한다.
     */
    public void reviseByAdmin(AnnouncementBasics incoming, Instant now) {
        validateAdminRevision(incoming);
        name = incoming.name();
        supplyType = incoming.supplyType();
        recruitmentType = incoming.recruitmentType();
        provider = incoming.provider();
        postedDate = incoming.postedDate();
        schedule().replaceWith(incoming.schedule());
        originalUrl = incoming.originalUrl();
        replaceReceptionPlaces(incoming.receptionPlaces());
        adminCorrection.reviseBasicInfo(now);
        sourceObservation.clearReview();
        lifecycle = lifecycle.confirmed();
    }

    /** 관리되는 목록을 바꾸지 않고 내용만 갈아 끼운다(Hibernate가 추적하는 컬렉션을 유지한다). */
    private void replaceReceptionPlaces(List<ReceptionPlace> incoming) {
        List<ReceptionPlace> copy = List.copyOf(incoming);
        receptionPlaces.clear();
        receptionPlaces.addAll(copy);
    }

    public static Announcement create(
            String sourceAnnouncementIdentifier,
            String previousSourceAnnouncementIdentifier,
            Announcement previousAnnouncement,
            String name,
            AnnouncementPublicationType status,
            RentalType supplyType,
            RecruitmentType recruitmentType,
            AgencyCode provider,
            LocalDate postedDate,
            LocalDate applicationStartDate,
            LocalDate applicationEndDate,
            LocalDate winnerAnnouncementDate,
            String originalUrl,
            String correctionCancellationReason,
            long viewCount,
            BigDecimal actualCompetitionRate,
            BigDecimal predictedCompetitionRate,
            List<ReceptionPlace> receptionPlaces
    ) {
        return new Announcement(
                sourceAnnouncementIdentifier,
                previousSourceAnnouncementIdentifier,
                previousAnnouncement,
                name,
                status,
                supplyType,
                recruitmentType,
                provider,
                postedDate,
                applicationStartDate,
                applicationEndDate,
                winnerAnnouncementDate,
                originalUrl,
                correctionCancellationReason,
                viewCount,
                actualCompetitionRate,
                predictedCompetitionRate,
                receptionPlaces
        );
    }

    public static Announcement create(
            String sourceAnnouncementIdentifier,
            String previousSourceAnnouncementIdentifier,
            Announcement previousAnnouncement,
            String name,
            String status,
            String supplyType,
            String recruitmentType,
            String provider,
            LocalDate postedDate,
            LocalDate applicationStartDate,
            LocalDate applicationEndDate,
            LocalDate winnerAnnouncementDate,
            String originalUrl,
            String correctionCancellationReason,
            long viewCount,
            List<ReceptionPlace> receptionPlaces
    ) {
        return create(
                sourceAnnouncementIdentifier,
                previousSourceAnnouncementIdentifier,
                previousAnnouncement,
                name,
                AnnouncementPublicationType.fromStoredValue(status),
                RentalType.fromStoredValue(supplyType),
                RecruitmentType.fromStoredValue(recruitmentType),
                AgencyCode.fromStoredValue(provider),
                postedDate,
                applicationStartDate,
                applicationEndDate,
                winnerAnnouncementDate,
                originalUrl,
                correctionCancellationReason,
                viewCount,
                receptionPlaces
        );
    }

    public static Announcement create(
            String sourceAnnouncementIdentifier,
            String previousSourceAnnouncementIdentifier,
            Announcement previousAnnouncement,
            String name,
            String status,
            String supplyType,
            String recruitmentType,
            String provider,
            LocalDate postedDate,
            LocalDate applicationStartDate,
            LocalDate applicationEndDate,
            LocalDate winnerAnnouncementDate,
            String originalUrl,
            String correctionCancellationReason,
            long viewCount,
            BigDecimal actualCompetitionRate,
            BigDecimal predictedCompetitionRate,
            List<ReceptionPlace> receptionPlaces
    ) {
        return create(
                sourceAnnouncementIdentifier,
                previousSourceAnnouncementIdentifier,
                previousAnnouncement,
                name,
                AnnouncementPublicationType.fromStoredValue(status),
                RentalType.fromStoredValue(supplyType),
                RecruitmentType.fromStoredValue(recruitmentType),
                AgencyCode.fromStoredValue(provider),
                postedDate,
                applicationStartDate,
                applicationEndDate,
                winnerAnnouncementDate,
                originalUrl,
                correctionCancellationReason,
                viewCount,
                actualCompetitionRate,
                predictedCompetitionRate,
                receptionPlaces
        );
    }

    static void validateNotBlank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + "은 필수다.");
        }
    }

    static void validateRequired(Object value, String fieldName) {
        if (value == null) {
            throw new IllegalArgumentException(fieldName + "은 필수다.");
        }
    }

    private void validateRevisionLink(
            AnnouncementPublicationType status,
            Announcement previousAnnouncement
    ) {
        if (status == AnnouncementPublicationType.ORIGINAL && previousAnnouncement != null) {
            throw new IllegalArgumentException("원공고는 이전 공고를 참조할 수 없다.");
        }
        if (status != AnnouncementPublicationType.ORIGINAL && previousAnnouncement == null) {
            throw new IllegalArgumentException("정정·취소공고는 이전 공고가 필수다.");
        }
    }

    private void validateNonNegative(long value, String fieldName) {
        if (value < 0) {
            throw new IllegalArgumentException(fieldName + "은 음수일 수 없다.");
        }
    }

    private void validateNonNegativeIfPresent(BigDecimal value, String fieldName) {
        if (value != null && value.signum() < 0) {
            throw new IllegalArgumentException(fieldName + "은 음수일 수 없다.");
        }
    }

}
