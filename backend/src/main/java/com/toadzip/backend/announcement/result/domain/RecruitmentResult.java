package com.toadzip.backend.announcement.result.domain;

import jakarta.persistence.AttributeOverride;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import java.time.LocalDate;
import java.util.regex.Pattern;

/**
 * 발표까지 끝난 모집에서 신청할 곳(주택군) 하나의 결과. 기관이 공개한 값 그대로다.
 *
 * @param recruitCount 모집인원. 예비입주자를 함께 뽑아 공급호수보다 많다
 * @param winner 당첨자 커트라인. 예비입주자만 뽑은 모집이면 비어 있다
 * @param waitlist 예비입주자 커트라인. 뽑힌 사람이 없으면 비어 있다
 */
@Embeddable
public record RecruitmentResult(
        @Enumerated(EnumType.STRING) @Column(nullable = false, length = 30) PurchasedRentalProgram program,
        @Column(nullable = false, length = 300) String announcementName,
        @Column(nullable = false) LocalDate announcementDate,
        @Embedded RecruitmentPlace place,
        @Column(nullable = false, length = 300) String unitName,
        @Column(nullable = false) int supplyCount,
        @Column(nullable = false) int recruitCount,
        @Column(nullable = false) int applicantCount,
        LocalDate resultDate,
        @Embedded
        @AttributeOverride(name = "rank", column = @Column(name = "winner_rank", length = 20))
        @AttributeOverride(name = "score", column = @Column(name = "winner_score"))
        Cutline winner,
        @Embedded
        @AttributeOverride(name = "rank", column = @Column(name = "waitlist_rank", length = 20))
        @AttributeOverride(name = "score", column = @Column(name = "waitlist_score"))
        Cutline waitlist
) {

    /** 든든전세는 한 건물을 면적마다 따로 모집해 이름 끝에 '- 60㎡ 미만', '- 60~70㎡'를 붙인다. */
    private static final Pattern AREA_CLASS = Pattern.compile("\\s*-\\s*\\d+(~\\d+)?\\s*㎡\\s*(미만|이상)?\\s*$");
    /** 인천은 이름 앞에 '24-1', '25-1(수시)'처럼 회차를, 충북은 앞뒤에 '260702공고_', '_2024.03.28 공고'처럼 공고일을 붙인다. */
    private static final Pattern ROUND_MARK = Pattern.compile("^(\\(수시\\))?\\d{2}-\\d+\\s*(\\(수시\\)|수시)?\\s"
            + "|^\\[?\\d{6}공고]?_?|_\\d{2,4}\\.?\\d{2}\\.?\\d{2}\\s*공고$");
    /** '월튼파크뷰Ⅱ'와 '월튼파크뷰'는 다른 건물이라 로마 숫자(U+2160~217F)는 남긴다. */
    private static final Pattern PUNCTUATION = Pattern.compile("[^0-9A-Za-z가-힣\\u2160-\\u217F]");
    private static final int MAX_NAME_LENGTH = 300;

    public RecruitmentResult {
        if (supplyCount < 0 || recruitCount < 0 || applicantCount < 0) {
            throw new IllegalArgumentException("모집 결과의 수는 0 이상이어야 합니다.");
        }
        if (announcementName.length() > MAX_NAME_LENGTH || unitName.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("모집 결과의 공고 이름과 신청할 곳 이름은 300자를 넘을 수 없습니다.");
        }
    }

    /** 신청할 곳 이름은 띄어쓰기와 괄호 표기, 덧붙인 회차·공고일·면적만 다르게 되풀이된다. */
    boolean isOf(String otherUnitName) {
        String name = comparable(unitName);
        // '.'처럼 기호뿐인 이름은 어디인지 알 수 없다.
        return !name.isEmpty() && name.equals(comparable(otherUnitName));
    }

    /** 살던 사람만 신청하는 모집은 몰리는 정도가 달라 일반 모집과 견줄 수 없다. */
    boolean isForSittingTenants() {
        return PurchasedRentalProgram.isForSittingTenants(announcementName);
    }

    private static String comparable(String name) {
        String building = AREA_CLASS.matcher(name.strip()).replaceFirst("");
        return PUNCTUATION.matcher(ROUND_MARK.matcher(building).replaceAll("")).replaceAll("");
    }
}
