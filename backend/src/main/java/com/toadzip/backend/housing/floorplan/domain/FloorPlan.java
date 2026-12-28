package com.toadzip.backend.housing.floorplan.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 기관이 내놓은 주택형 평면도 한 장. 이름은 기관이 적은 그대로 둔다. 투시도는 없는 것이 많다.
 *
 * @param exclusiveArea 기관이 그림과 함께 적은 전용면적. 적지 않았으면 비어 있다
 */
public record FloorPlan(
        String typeName, BigDecimal exclusiveArea, String imageUrl, String perspectiveImageUrl, FloorPlanSource source
) {

    // "36A-고령자", "16청년"처럼 형 바로 뒤에 신청 대상을 붙여 적기도 한다.
    private static final Pattern UNIT_NAME =
            Pattern.compile("^(\\d[\\w.,/~·・ㆍ㎡-]*?(?:형|타입|평)?)(?=[\\s(\\[]|-?[가-힣]|$)");
    // 같은 형이라도 주거약자용은 집 안 설비가 다르다.
    private static final String ACCESSIBLE_HOME = "약자";

    public FloorPlan {
        if (typeName == null || typeName.isBlank() || imageUrl == null || imageUrl.isBlank()) {
            throw new IllegalArgumentException("평면도에는 주택형 이름과 그림 주소가 있어야 합니다.");
        }
        typeName = typeName.strip().replaceAll("\\s+", " ");
        if (exclusiveArea != null) {
            exclusiveArea = comparable(exclusiveArea);
        }
    }

    public FloorPlan(String typeName, String imageUrl, String perspectiveImageUrl, FloorPlanSource source) {
        this(typeName, null, imageUrl, perspectiveImageUrl, source);
    }

    /** 신청 대상을 뺀 주택형 이름("21A(대학생, 청년)" → "21A"). 형으로 시작하지 않는 이름("청년")은 비어 있다. */
    Optional<String> unitName() {
        Matcher matcher = UNIT_NAME.matcher(typeName);
        if (matcher.find()) {
            return Optional.of(matcher.group(1));
        }
        return Optional.empty();
    }

    boolean isForAccessibleHome() {
        return typeName.contains(ACCESSIBLE_HOME);
    }

    /** 크기순으로 늘어놓을 때의 전용면적. 적힌 면적이 없으면 이름의 면적 숫자이고, 그것도 없으면 null이다. */
    BigDecimal size() {
        if (exclusiveArea != null) {
            return exclusiveArea;
        }
        return UnitCode.read(typeName).stream().findFirst().map(code -> BigDecimal.valueOf(code.area())).orElse(null);
    }

    boolean hasArea(BigDecimal area) {
        return exclusiveArea != null && exclusiveArea.equals(comparable(area));
    }

    /** 원천마다 소수 자릿수가 달라(39.7393, 39.74) 둘째 자리로 맞춰 견준다. */
    private static BigDecimal comparable(BigDecimal area) {
        return area.setScale(2, RoundingMode.HALF_UP);
    }
}
