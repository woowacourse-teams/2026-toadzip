package com.toadzip.backend.eligibility.domain;

import static com.toadzip.backend.eligibility.domain.AnnouncementLabels.compact;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * 집이 있어도 신청을 받는 모집이 적는 말('해당지역 또는 연접지역에 주택이 없을 경우 허용, 소형·저가주택은 무주택 간주')을 신청할 사람이 읽을
 * 말로 쓴다. 지역 이름과 가격은 공고마다 달라 공고문에서 확인하게 한다. 아는 말로만 된 문구만 바꾼다. 다른 말(받지 않는다는 말, 분양권,
 * 나이나 거주 조건)이 섞였으면 줄이면서 뜻이 바뀌거나 그 조건이 사라지므로 바꾸지 않는다.
 */
final class HomeOwnerRelief {
    /** 지역 뒤 괄호에 적은 시·군·구 이름. */
    private static final String PLACES = "\\*?(?:\\([가-힣]+[시군구](?:[,·ㆍ][가-힣]+[시군구])*\\))?";
    private static final Pattern HOUSE_ELSEWHERE = Pattern.compile("(?:(?:해당|주택건설)(?:지역" + PLACES
            + ")?(?:또는|및|과|와))?연접지역" + PLACES + "[에내]주택이없(?:을경우|는경우|을것|거나|으면)(?:(?:입주)?허용(?:하[고며])?)?");
    private static final Pattern SMALL_HOUSE = Pattern.compile(
            "소형[^가-힣]?저가주택\\*?(?:은|도|인경우)?(?:무주택(?:[으자]로)?간주(?:하[고며])?|허용(?:하[고며])?)");
    /** 완화 문구를 뺀 나머지에 있어도 뜻이 달라지지 않는 말. */
    private static final Pattern NEUTRAL = Pattern.compile(
            "「주택공급에관한규칙」제\\d+조(?:제\\d+[항호])*|세대(?:구성)?원(?:전원|모두)?무주택|무주택(?:세대구성원|요건|기준|자)?|단(?=,)|및|[^가-힣A-Za-z0-9]");

    private HomeOwnerRelief() {
    }

    static Optional<String> plain(String asWritten) {
        String written = compact(asWritten);
        boolean elsewhere = HOUSE_ELSEWHERE.matcher(written).find();
        boolean small = SMALL_HOUSE.matcher(written).find();
        String rest = SMALL_HOUSE.matcher(HOUSE_ELSEWHERE.matcher(written).replaceAll(" ")).replaceAll(" ");
        if (!elsewhere && !small || !NEUTRAL.matcher(rest).replaceAll("").isEmpty()) {
            return Optional.empty();
        }
        List<String> relieved = new ArrayList<>();
        if (elsewhere) {
            relieved.add("이 주택이 있는 지역과 그 옆 지역(연접지역)에 집이 " + (small ? "없거나" : "없으면"));
        }
        if (small) {
            relieved.add("작고 값이 낮은 집(소형·저가주택)만 있으면");
        }
        return Optional.of("집이 없어야 해요. 다만 " + String.join(", ", relieved)
                + " 집이 있어도 신청할 수 있어요. 자세한 기준은 공고문에서 확인해 주세요");
    }
}
