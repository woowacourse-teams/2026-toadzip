package com.toadzip.backend.announcement.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/**
 * 공고가 따르는 원천. 처음 만든 원천 키로 시작하고, 정정공고 확인처럼 공식 근거로 다른 원천 공고를 따르게 되면 바뀐다. 같은 원천 키를 따르는
 * 공고 가운데 휴지통이 아닌 가장 작은 ID가 그 원천의 정제를 이어받는다. 공식 근거로 확인한 원천은 다른 원천으로 바꿀 수 없다.
 */
@Embeddable
public class FollowedSource {

    @Column(name = "followed_source_key", nullable = false)
    private String key;

    /** 이전 공고가 따르던 원천 키. 정정·취소공고를 이을 때 이전 공고의 원천을 남긴다. */
    @Column(name = "previous_followed_source_key")
    private String previousKey;

    @Column(name = "followed_source_confirmed", nullable = false)
    private boolean confirmed;

    protected FollowedSource() {
    }

    static FollowedSource of(SourceKey key) {
        FollowedSource source = new FollowedSource();
        source.key = key.value();
        return source;
    }

    SourceKey key() {
        return SourceKey.parse(key);
    }

    /** 이전 공고가 따르던 원천. 이전 공고를 잇지 않았으면 null이다. */
    SourceKey previousKey() {
        return previousKey == null ? null : SourceKey.parse(previousKey);
    }

    boolean isConfirmed() {
        return confirmed;
    }

    /** 공식 근거로 이 원천을 따른다고 확인한다. 이미 다른 원천을 확인했으면 바꿀 수 없다. */
    void confirm(SourceKey source) {
        if (confirmed && !key.equals(source.value())) {
            throw new IllegalArgumentException("확인된 LH 공고 원천을 바꿀 수 없습니다.");
        }
        key = source.value();
        confirmed = true;
    }

    void recordPrevious(SourceKey previous) {
        previousKey = previous.value();
    }
}
