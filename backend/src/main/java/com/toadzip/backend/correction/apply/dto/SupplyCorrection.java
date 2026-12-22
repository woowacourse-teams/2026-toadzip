package com.toadzip.backend.correction.apply.dto;

import com.toadzip.backend.announcement.dto.request.RejectUnknownJsonFields;
import com.toadzip.backend.announcement.supply.dto.SupplySheetInput;
import com.toadzip.backend.announcement.supply.dto.SupplySheetView;
import com.toadzip.backend.datachange.exception.AdminDataInvalidException;
import com.toadzip.backend.housing.domain.RentalType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/** 공급정보 편집표와 PDF 보정이 함께 쓰는 공고 공급표 보정 요청·응답. */
public final class SupplyCorrection {
    private SupplyCorrection() { }

    /**
     * 공급 보정 작업실. snapshotToken은 공급표·공고 단지와 준비 단지 연결을 덮는다. announcementComplexes는 정본 공고 단지, agencyComplexes는
     * 기관 준비 단지다. applicationTypeNames는 이 공고 주택형의 신청형 이름(중복 없음), supplyConfirmed는 공고 공급표(정본)를
     * 확정했는지다. 확정 전 공고의 sheet는 비어 있다.
     */
    public record Workspace(String snapshotToken, long version, SupplySheetView sheet,
            List<AnnouncementComplexView> announcementComplexes, List<AgencyComplexView> agencyComplexes,
            List<String> applicationTypeNames, List<String> warnings, boolean supplyConfirmed) { }

    /**
     * linkMethod는 AUTO·ADMIN·MIGRATED, 연결이 없으면(휴지통 단지 포함) null이다. rowCount는 이 공고 단지의 주택형 수다.
     * housingComplexId는 한 곳에만 이었을 때 그 단지이고, housingComplexes는 이은 단지 전부다(SH 지구는 여러 곳).
     */
    public record AnnouncementComplexView(long id, String name, String roadAddress, Long housingComplexId, String housingComplexName,
            String linkMethod, int rowCount, List<LinkedComplex> housingComplexes) { }
    public record LinkedComplex(long id, String name, String roadAddress) { }
    /** 기관(LH·GH) 준비 단지. 화면이 참고하는 힌트이며 관리자가 연결을 바꾸지 않는다. linkMethod는 연결이 없으면(휴지통 단지 포함) null이다. */
    public record AgencyComplexView(long id, String name, String roadAddress, Long housingComplexId,
            String housingComplexName, String linkMethod, boolean presentInSource) { }
    /**
     * 공고문 PDF 단지의 단지 찾기 요청. rentalType이 없으면 저장된 공고 값이다. overviews는 공고문 단지 개요, sheetComplexNames는 공급표
     * 주택형의 단지명(빈 문자열 포함)이다.
     */
    public record ComplexResolutionRequest(RentalType rentalType,
            @NotNull @Size(max = SupplySheetInput.MAX_COMPLEXES) List<@NotNull @Valid ComplexOverview> overviews,
            @NotNull @Size(max = SupplySheetInput.MAX_COMPLEXES) List<@NotNull @Size(max = 255) String> sheetComplexNames)
            implements RejectUnknownJsonFields { }
    public record ComplexOverview(@NotNull @Size(max = 255) String name, @Size(max = 500) String address,
            @PositiveOrZero Integer totalHouseholdCount) implements RejectUnknownJsonFields { }
    /** LINKED는 단지가 정해졌고, CHOOSE는 후보 가운데 관리자가 고르고, CONFLICT는 두 주소가 다른 단지를 가리키며, NEW는 등록된 단지가 없다. */
    public enum ComplexOutcome { LINKED, CHOOSE, CONFLICT, NEW }
    /** 같은 곳 후보 단지. renamable이면 관리자가 고치거나 등록하지 않은 단지라 공고 단지명으로 바뀔 수 있다. */
    public record ComplexCandidate(long housingComplexId, String name, String roadAddress, RentalType supplyType,
            Integer totalHouseholdCount, boolean renamable) { }
    /** PDF 단지와 짝지은 이 공고의 기관 준비 단지. */
    public record PairedAgencyComplex(long id, String name, String roadAddress, Long housingComplexId,
            String housingComplexName) { }
    /**
     * PDF 단지 하나의 단지 찾기 결과. name은 정본 공고 단지 이름(공급표 단지명, 비면 짝 개요 이름, 비면 짝 준비 단지 이름)이고 없으면 null이다.
     * housingComplexId는 LINKED일 때의 단지이고, candidates는 LINKED면 그 하나다. reason은 LINKED가 아닐 때 운영자에게 보일 사유다.
     */
    public record ComplexResolution(String sheetName, String name, String address, Integer totalHouseholdCount,
            PairedAgencyComplex agencyComplex, ComplexOutcome outcome, Long housingComplexId,
            String housingComplexName, List<ComplexCandidate> candidates, String reason) { }
    /** complexes는 요청 공급표 단지명(중복 없음) 순서이고, missingFromSheet은 주소가 있는데 공급표에 없는 개요 단지 이름이다. */
    public record ComplexResolutions(List<ComplexResolution> complexes, List<String> missingFromSheet) { }
    /** 연결할 단지. 한 곳이면 housingComplexId, 공고 단지가 여러 곳을 함께 부르면 housingComplexIds로 보낸다. 둘 중 하나만 보낸다. */
    public record ComplexLinkRequest(@NotBlank @Size(max = 200) String snapshotToken, @Positive Long housingComplexId,
            @Size(min = 2, max = 100) List<@NotNull @Positive Long> housingComplexIds) {

        /** 고른 단지. 겹쳐 보낸 단지는 한 번만 센다. */
        public Set<Long> complexIds() {
            if ((housingComplexId == null) == (housingComplexIds == null)) {
                throw new AdminDataInvalidException("연결할 단지를 고르세요.");
            }
            return housingComplexIds == null ? Set.of(housingComplexId) : new TreeSet<>(housingComplexIds);
        }
    }
    /**
     * after는 저장할 공급표다. 저장된 개체는 보기 key, 새 개체는 요청 key(new:*)를 쓴다. replacedHousingTypes는 warnings 가운데 저장하면
     * 휴지통으로 옮길 숫자 형명 주택형 안내, severalComplexLinks는 단지 여러 곳에 잇는 공고 단지 안내다. 공급표 비교에는 나오지 않는 변경이라
     * 화면이 문장 모양에 기대지 않고 적용 확인 창에 보인다.
     */
    public record Preview(String confirmationToken, SupplySheetView before, SupplySheetView after, List<String> warnings,
            List<String> replacedHousingTypes, List<String> severalComplexLinks) { }
    public record Applied(long changeId, boolean alreadyApplied, Workspace workspace) { }
    public record Request(
            @NotNull UUID operationId,
            @NotBlank @Size(max = 64) String snapshotToken,
            @NotBlank @Size(max = 2000) String reason,
            @NotBlank @Size(max = 2048) @Pattern(regexp = "^https?://[^\\s]+$") String sourceUrl,
            @Size(max = 100) String sourcePage,
            @NotNull @Valid SupplySheetInput sheet) implements RejectUnknownJsonFields { }
    public record Apply(@NotNull @Valid Request correction,
            @NotBlank @Size(max = 64) String confirmationToken) { }
}
