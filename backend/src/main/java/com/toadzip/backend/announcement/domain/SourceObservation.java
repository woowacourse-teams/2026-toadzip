package com.toadzip.backend.announcement.domain;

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
 * 정제가 기관 원천을 관찰한 기록이다. 기관 원천 값이 사람이 정한 공고 값과 달라졌는지 알리는 원천 검토 표시를 갖는다. 마지막 정제가 본 원천 지문과 사람이 확인한 원천 지문을 두어,
 * 이미 확인한 차이는 원천이 다시 바뀔 때까지 다시 알리지 않는다.
 */
@Embeddable
public class SourceObservation {

    @Column(nullable = false)
    @ColumnDefault("false")
    private boolean sourceReviewRequired;

    /** 마지막 정제가 본 기관 원천(기본 정보·LH 일정)의 지문이다. */
    @Column(length = 64)
    private String sourceFingerprint;

    /** 관리자가 원천 변경 확인을 마치거나 자동 공개가 공고문으로 값을 정할 때 본 원천 지문이다. 원천이 이 지문과 같으면 원천 검토 대상으로 다시 표시하지 않는다. */
    @Column(length = 64)
    private String sourceReviewAcknowledgedFingerprint;

    protected SourceObservation() {
    }

    static SourceObservation none() {
        return new SourceObservation();
    }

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
    void observe(List<String> values) {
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
