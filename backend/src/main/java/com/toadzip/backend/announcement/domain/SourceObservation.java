package com.toadzip.backend.announcement.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.hibernate.annotations.ColumnDefault;

/**
 * 공고와 기관 원천의 관계다. 공고가 따르는 원천, 정제가 본 원천 지문, 기관 원천 값이 사람이 정한 공고 값과 달라졌는지 알리는 원천 검토
 * 표시를 갖고, 정제가 원천을 관찰할 때 공고 값을 원천에 맞출지 검토로 알릴지 정한다.
 *
 * <p>따르는 원천은 처음 만든 원천 키로 시작하고, 정정공고 확인처럼 공식 근거로 다른 원천 공고를 따르게 되면 바뀐다. 같은 원천 키를 따르는
 * 공고 가운데 휴지통이 아닌 가장 작은 ID가 그 원천의 정제를 이어받는다. 공식 근거로 확인한 원천은 다른 원천으로 바꿀 수 없다.
 *
 * <p>마지막 정제가 본 원천 지문과 사람이 확인한 원천 지문을 두어, 이미 확인한 차이는 원천이 다시 바뀔 때까지 다시 알리지 않는다.
 */
@Embeddable
class SourceObservation {

    @Column(name = "followed_source_key", nullable = false)
    private String followedSourceKey;

    /** 이전 공고가 따르던 원천 키. 정정·취소공고를 이을 때 이전 공고의 원천을 남긴다. */
    @Column(name = "previous_followed_source_key")
    private String previousFollowedSourceKey;

    @Column(name = "followed_source_confirmed", nullable = false)
    private boolean followedSourceConfirmed;

    @Column(nullable = false)
    @ColumnDefault("false")
    private boolean sourceReviewRequired;

    /** 마지막 정제가 본 기관 원천(기본 정보·원천 행)의 지문이다. */
    @Column(length = 64)
    private String sourceFingerprint;

    /** 관리자가 원천 변경 확인을 마치거나 자동 공개가 공고문으로 값을 정할 때 본 원천 지문이다. 원천이 이 지문과 같으면 원천 검토 대상으로 다시 표시하지 않는다. */
    @Column(length = 64)
    private String sourceReviewAcknowledgedFingerprint;

    protected SourceObservation() {
    }

    /** 처음 만든 원천을 따르는 관찰. */
    static SourceObservation following(SourceKey key) {
        SourceObservation observation = new SourceObservation();
        observation.followedSourceKey = key.value();
        return observation;
    }

    // ---- 따르는 원천 ----

    SourceKey followedSource() {
        return SourceKey.parse(followedSourceKey);
    }

    /** 이전 공고가 따르던 원천. 이전 공고를 잇지 않았으면 null이다. */
    SourceKey previousFollowedSource() {
        return previousFollowedSourceKey == null ? null : SourceKey.parse(previousFollowedSourceKey);
    }

    boolean isFollowedSourceConfirmed() {
        return followedSourceConfirmed;
    }

    /** 공식 근거로 이 원천을 따른다고 확인한다. 이미 다른 원천을 확인했으면 바꿀 수 없다. */
    void confirmFollowedSource(SourceKey source) {
        if (followedSourceConfirmed && !followedSourceKey.equals(source.value())) {
            throw new IllegalArgumentException("확인된 공고 원천을 바꿀 수 없습니다.");
        }
        followedSourceKey = source.value();
        followedSourceConfirmed = true;
    }

    void recordPreviousFollowedSource(SourceKey previous) {
        previousFollowedSourceKey = previous.value();
    }

    // ---- 원천 반영 ----

    /**
     * 기관 원천 값을 관찰한다. 규칙은 기관마다 같다. 원천을 따르는 상태(미확정)면 원천이 알려 준 기본정보·유형을 따르고, 일정을 주는 원천이면
     * 일정 전체를 따른다(못 읽은 값은 비운다). 관리자가 일정을 확인했으면 일정은 지키고 다르면 원천 검토로 알린다. 확정 상태면 덮지 않고
     * 원천이 알려 준 값이 다르면 원천 검토로 알린다. 정정 사유는 상태와 관계없이 관리자가 고치지 않고 정정 증빙으로 정하지 않았으면 원천을
     * 따른다. 원천이 공고에 딸린 행(일정 행 등)도 주는 기관이면 정제가 그 행을 먼저 맞추고, 원천을 따르지 않는 공고가 지키는 행이 원천과
     * 달랐으면(keptRowsDiffer) 원천 검토로 알린다. 마지막에 원천 지문을 남겨, 관리자나 자동 공개가 확인한 원천과 같으면 원천 검토 표시를
     * 다시 끈다. 값을 바꿨으면 true다(정정 사유는 세지 않는다). 휴지통 공고는 공고가 먼저 거른다.
     */
    boolean observe(Announcement announcement, AgencyAnnouncementSnapshot source, boolean keptRowsDiffer) {
        if (keptRowsDiffer) {
            requireReview();
        }
        boolean changed = followSource(announcement, source);
        recordFingerprint(source.fingerprintValues());
        return changed;
    }

    private boolean followSource(Announcement announcement, AgencyAnnouncementSnapshot source) {
        followCorrectionReason(announcement, source.correctionReason());
        Set<BasicInfoField> differing = differingKnownBasicInfo(announcement, source);
        boolean scheduleDiffers = source.schedule() != null
                && announcement.schedule().differsFromKnown(source.schedule());
        if (!announcement.followsSource()) {
            if (!differing.isEmpty() || scheduleDiffers) {
                requireReview();
            }
            return false;
        }
        announcement.followBasicInfo(differing, source);
        boolean scheduleChanged = followSchedule(announcement, source.schedule(), scheduleDiffers);
        return scheduleChanged || !differing.isEmpty();
    }

    /** 원천이 알려 준(null·빈 값이 아닌) 기본정보 가운데 지금 값과 다른 칸. 원천이 모르는 값은 사람이 정한 값과 다르다고 보지 않는다. */
    private static Set<BasicInfoField> differingKnownBasicInfo(Announcement announcement,
            AgencyAnnouncementSnapshot source) {
        Set<BasicInfoField> differing = EnumSet.noneOf(BasicInfoField.class);
        for (BasicInfoField field : BasicInfoField.values()) {
            if (field.differs(announcement, source)) {
                differing.add(field);
            }
        }
        return differing;
    }

    /** 일정을 주는 원천이면 일정을 묶음째 따른다. 관리자가 확인한 일정은 지키고 원천이 알려 준 날짜가 다르면 원천 확인을 켠다. */
    private boolean followSchedule(Announcement announcement, AgencyAnnouncementSnapshot.Schedule source,
            boolean differsFromKnown) {
        if (source == null) {
            return false;
        }
        if (announcement.adminCorrection().protectsSchedule()) {
            if (differsFromKnown) {
                requireReview();
            }
            return false;
        }
        return announcement.schedule().follow(source);
    }

    /** 관리자가 고칠 수 없는 정정 사유는 관리자가 기본정보를 고치지 않고 정정 증빙으로 정하지 않았으면 원천이 준 값을 따른다. */
    private static void followCorrectionReason(Announcement announcement, String sourceCorrectionReason) {
        if (sourceCorrectionReason == null || !announcement.adminCorrection().followsSourceCorrectionReason()
                || announcement.getRevisionEvidenceUrl() != null) {
            return;
        }
        announcement.followCorrectionReason(sourceCorrectionReason);
    }

    /** 원천이 주는 기본정보 칸. 칸마다 원천이 그 값을 알려 줬는지와 지금 값과 다른지를 한곳에 둔다. 따를 때는 공고가 칸을 바꾼다. */
    enum BasicInfoField {
        NAME {
            boolean differs(Announcement announcement, AgencyAnnouncementSnapshot source) {
                return known(source.name()) && !source.name().equals(announcement.getName());
            }
        },
        POSTED_DATE {
            boolean differs(Announcement announcement, AgencyAnnouncementSnapshot source) {
                return source.postedDate() != null && !source.postedDate().equals(announcement.getPostedDate());
            }
        },
        ORIGINAL_URL {
            boolean differs(Announcement announcement, AgencyAnnouncementSnapshot source) {
                return known(source.originalUrl()) && !source.originalUrl().equals(announcement.getOriginalUrl());
            }
        },
        SUPPLY_TYPE {
            boolean differs(Announcement announcement, AgencyAnnouncementSnapshot source) {
                return source.supplyType() != null && source.supplyType() != announcement.getSupplyType();
            }
        },
        RECRUITMENT_TYPE {
            boolean differs(Announcement announcement, AgencyAnnouncementSnapshot source) {
                return source.recruitmentType() != null
                        && source.recruitmentType() != announcement.getRecruitmentType();
            }
        };

        abstract boolean differs(Announcement announcement, AgencyAnnouncementSnapshot source);
    }

    private static boolean known(String value) {
        return value != null && !value.isBlank();
    }

    // ---- 원천 검토 표시 ----

    boolean isReviewRequired() {
        return sourceReviewRequired;
    }

    void requireReview() {
        sourceReviewRequired = true;
    }

    void clearReview() {
        sourceReviewRequired = false;
    }

    /** 이번 정제가 본 원천 값을 지문으로 남기고, 사람이 확인한 원천과 같으면 원천 검토 표시를 끈다. */
    private void recordFingerprint(List<String> values) {
        sourceFingerprint = fingerprint(values);
        if (sourceFingerprint.equals(sourceReviewAcknowledgedFingerprint)) {
            sourceReviewRequired = false;
        }
    }

    /** 관리자가 원천 변경을 확인했다. 확인할 원천 변경이 없으면 거절한다. */
    void acknowledge() {
        if (!sourceReviewRequired) {
            throw new IllegalStateException("확인할 원천 변경이 없습니다.");
        }
        sourceReviewAcknowledgedFingerprint = sourceFingerprint;
        sourceReviewRequired = false;
    }

    /** 자동 공개가 공고문으로 값을 정했다. 지금 원천과의 차이는 원천이 다시 바뀔 때까지 알리지 않는다. */
    void acknowledgeAsOfNotice() {
        sourceReviewAcknowledgedFingerprint = sourceFingerprint;
    }

    private static String fingerprint(List<String> values) {
        String joined = String.join("\u001e", values.stream().map(value -> Objects.toString(value, "")).toList());
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(joined.getBytes(StandardCharsets.UTF_8)));
        }
        catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
