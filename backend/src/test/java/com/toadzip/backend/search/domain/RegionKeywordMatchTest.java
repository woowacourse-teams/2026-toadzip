package com.toadzip.backend.search.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class RegionKeywordMatchTest {

    @Test
    void 모든_단어에_걸린_지역만_남긴다() {
        var regions = RegionKeywordMatch.matchingAllTokens(List.of(
                List.of("11110", "11680", "1111010100"),
                List.of("11110", "1111010100"),
                List.of("1111010100", "26110")
        ), Function.identity());

        assertThat(regions).containsExactly("1111010100");
    }

    @Test
    void 찾을_단어가_없으면_지역도_없다() {
        assertThat(RegionKeywordMatch.matchingAllTokens(List.<List<String>>of(), Function.identity())).isEmpty();
    }
}
