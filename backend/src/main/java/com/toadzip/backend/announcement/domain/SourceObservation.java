package com.toadzip.backend.announcement.domain;

import com.toadzip.backend.datachange.exception.AdminDataConflictException;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import org.hibernate.annotations.ColumnDefault;

/**
 * 공고와 기관 원천의 관계다. 공고가 따르는 원천, 정제가 본 원천 지문, 기관 원천 값이 사람이 정한 공고 값과 달라졌는지 알리는 원천 검토
 * 표시를 갖는다. 공고 값을 원천에 맞출지 검토로 알릴지는 공고가 정한다({@link Announcement#observeSource}).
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
    void recordFingerprint(List<String> values) {
        sourceFingerprint = fingerprint(values);
        if (sourceFingerprint.equals(sourceReviewAcknowledgedFingerprint)) {
            sourceReviewRequired = false;
        }
    }

    /** 관리자가 원천 변경을 확인했다. 확인할 원천 변경이 없으면 거절한다. */
    void acknowledge() {
        if (!sourceReviewRequired) {
            throw new AdminDataConflictException("확인할 원천 변경이 없습니다.");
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
