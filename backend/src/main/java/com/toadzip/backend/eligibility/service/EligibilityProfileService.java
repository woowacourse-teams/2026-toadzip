package com.toadzip.backend.eligibility.service;

import com.toadzip.backend.eligibility.domain.EligibilityProfile;
import com.toadzip.backend.eligibility.domain.InputValue;
import com.toadzip.backend.eligibility.domain.FamilyDetailsState;
import com.toadzip.backend.eligibility.domain.ProfileField;
import com.toadzip.backend.eligibility.domain.ValueState;
import com.toadzip.backend.eligibility.dto.EligibilityRequests.SaveProfile;
import com.toadzip.backend.eligibility.dto.EligibilityResponses.Catalog;
import com.toadzip.backend.eligibility.dto.EligibilityResponses.InputField;
import com.toadzip.backend.eligibility.dto.EligibilityResponses.Profile;
import com.toadzip.backend.eligibility.exception.InvalidEligibilityException;
import com.toadzip.backend.eligibility.repository.EligibilityJsonCodec;
import com.toadzip.backend.eligibility.repository.EligibilityProfileRepository;
import com.toadzip.backend.eligibility.repository.EligibilityRegionMembership;
import com.toadzip.backend.eligibility.repository.EligibilityWorkRepository;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

@Service
@PreAuthorize("hasRole('USER')")
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class EligibilityProfileService {
    private final EligibilityProfileRepository profiles;
    private final EligibilityRegionMembership regions;
    private final EligibilityJsonCodec codec;
    private final Clock clock;
    private final EligibilityWorkRepository work;

    public EligibilityProfileService(
            EligibilityProfileRepository profiles,
            EligibilityRegionMembership regions,
            EligibilityJsonCodec codec,
            Clock clock, EligibilityWorkRepository work) {
        this.profiles = profiles;
        this.regions = regions;
        this.codec = codec;
        this.clock = clock;
        this.work = work;
    }

    public Profile find(long userId) {
        return Profile.of(profiles.find(userId), work.profileProgress(userId).state());
    }

    @Transactional
    public Profile save(long userId, SaveProfile request) {
        EligibilityProfile profile = request.profile();
        profile.validate(LocalDate.now(clock.withZone(ZoneId.of("Asia/Seoul"))));
        InputValue residence = profile.value(ProfileField.RESIDENCE_REGION);
        if (residence.hasValue() && !regions.isKnown(residence.value().code())) {
            throw new InvalidEligibilityException("지역 카탈로그에 등록된 거주지역 코드를 입력해 주세요.");
        }
        profiles.lockUser(userId);
        return Profile.of(
                profiles.save(
                        userId, request.expectedVersion(), codec.write(profile), clock.instant()), "PENDING");
    }

    public Catalog catalog() {
        return new Catalog(
                EligibilityProfile.CONTRACT_VERSION,
                Arrays.stream(ProfileField.values()).map(this::field).toList(),
                List.of(ValueState.values()),
                List.of(FamilyDetailsState.values()),
                Map.of(
                        ProfileField.Flow.ALWAYS,
                        "현재 기본 입력. 모르는 값은 UNKNOWN으로 둘 수 있습니다.",
                        ProfileField.Flow.UNMARRIED,
                        "미혼일 때 수집하며 독립은 세대분리 기준입니다.",
                        ProfileField.Flow.WITH_FAMILY,
                        "한부모 또는 부부/예비부부일 때 수집합니다.",
                        ProfileField.Flow.COUPLE,
                        "부부/예비부부일 때 수집합니다. 예정일은 실제 신고일이 아닙니다.",
                        ProfileField.Flow.OPTIONAL_FAMILY,
                        "선택 입력입니다. SKIPPED로 생략해도 다른 비교는 이용할 수 있습니다.",
                        ProfileField.Flow.PARENTS_EXCEPTION,
                        "미혼 대학생이 세대분리했고 본인 월소득이 0임을 입력한 경우에만 수집합니다."),
                "만 19세 이상 개인의 현재 입력을 비교합니다. 법정 세대 범위와 공적자료 산정 방식은 공고에서 확인해 주세요.");
    }

    private InputField field(ProfileField field) {
        return new InputField(
                field,
                field.type(),
                field.label(),
                field.unit(),
                field.flow(),
                field.optional(),
                choices(field),
                field.note());
    }

    private List<String> choices(ProfileField field) {
        return switch (field.type()) {
            case FAMILY_TYPE -> List.of("UNMARRIED", "SINGLE_PARENT", "COUPLE_OR_ENGAGED");
            case CHILD_DATE -> List.of("BORN", "EXPECTED");
            case MARRIAGE_DATE -> List.of("REGISTERED", "PLANNED");
            default -> List.of();
        };
    }
}
