package com.toadzip.backend.ingest.lh.refinement.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.Set;
import org.junit.jupiter.api.Test;

class LhSourceIdentifierTest {

    @Test
    void LH_원천_식별자는_공고_종류_순번_순서로_만든다() {
        assertThat(LhSourceIdentifier.source("PAN-1", "SCHEDULE", 2)).isEqualTo("LH:PAN-1:SCHEDULE:2");
    }

    @Test
    void 지정한_LH_공고의_원천만_고르고_공고_번호가_앞부분만_같은_공고는_제외한다() {
        assertThat(LhSourceIdentifier.isLhSourceOfAny("LH:PAN-1:SUPPLY:0", Set.of("PAN-1"))).isTrue();
        assertThat(LhSourceIdentifier.isLhSourceOfAny("LH:PAN-10:SUPPLY:0", Set.of("PAN-1"))).isFalse();
        assertThat(LhSourceIdentifier.isLhSourceOfAny(null, Set.of("PAN-1"))).isFalse();
    }

    @Test
    void 빈_LH_공고_ID는_예외_없이_건너뛴다() {
        assertThat(LhSourceIdentifier.isLhSourceOfAny("LH:PAN-1:SUPPLY:0", Arrays.asList("", null, " "))).isFalse();
        assertThat(LhSourceIdentifier.isLhSourceOfAny("LH:PAN-1:SUPPLY:0", Arrays.asList("", "PAN-1"))).isTrue();
    }
}
