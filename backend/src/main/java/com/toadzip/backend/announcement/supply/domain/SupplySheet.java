package com.toadzip.backend.announcement.supply.domain;

import com.toadzip.backend.announcement.supply.domain.SupplyQuota.Kind;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.HousingType;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 공고 하나의 공급표(공급행·칸·수량 묶음·임대조건)를 읽는 쪽이 같은 규칙으로 수를 세게 하는 읽기 모델이다. 정본(공고 공급표 엔티티)을
 * {@link #of}로 읽는다.
 *
 * <ul>
 *   <li>공급행 모집수는 멤버가 모두 그 행의 칸인 묶음의 합이다.</li>
 *   <li>칸 하나만 멤버인 묶음은 그 대상만의 수, 한 행 안의 칸 여럿(행의 모든 칸은 아님)이 멤버인 묶음은 대상끼리 함께 쓰는 수다.</li>
 *   <li>여러 공급행에 걸친 묶음은 행 모집수에 넣지 않고 함께 모집하는 수로 따로 보인다.</li>
 *   <li>공고 모집수 합계는 보이는 행의 칸을 멤버로 가진 묶음을 한 번씩 더한다.</li>
 * </ul>
 *
 * <p>보이는 행({@link #rows})은 관리자가 제외하지 않은 행이다. 제외한 행의 칸도 묶음 멤버로는 남아 여러 행에 걸친 묶음을 가린다.
 */
public final class SupplySheet {

    private static final Comparator<Cell> CELL_ORDER = Comparator.comparingInt(Cell::displayOrder)
            .thenComparingInt(Cell::targetOrder).thenComparingLong(Cell::id);

    private final List<Row> rows;
    private final Map<Long, Cell> cellsById = new HashMap<>();
    private final Map<Long, List<Cell>> cellsByRow;
    private final List<Quota> quotas;
    private final Map<Long, List<Quota>> quotasByCell = new HashMap<>();
    private final Map<Long, Lease> leaseByCell = new HashMap<>();

    private SupplySheet(List<Row> rows, Collection<Cell> cells, Collection<Quota> quotas, Collection<Lease> leases) {
        this.rows = List.copyOf(rows);
        cells.forEach(cell -> cellsById.put(cell.id(), cell));
        this.cellsByRow = cells.stream().sorted(CELL_ORDER)
                .collect(Collectors.groupingBy(Cell::rowId, LinkedHashMap::new, Collectors.toList()));
        this.quotas = quotas.stream().sorted(Comparator.comparingLong(Quota::id)).toList();
        for (Quota quota : this.quotas) {
            quota.members().forEach(member -> quotasByCell.computeIfAbsent(member, ignored -> new ArrayList<>()).add(quota));
        }
        for (Lease lease : leases) {
            lease.members().forEach(member -> leaseByCell.put(member, lease));
        }
    }

    /**
     * 정본 공급표. 공급행은 공고 하나의 행 전부(제외한 행 포함)이고, 칸·묶음·임대조건도 그 공고의 것이다. 공급행 순서는 표시 순서, ID다.
     */
    public static SupplySheet of(List<SupplyRow> supplyRows, Collection<SupplyRowTarget> cells,
            Collection<SupplyQuota> quotas, Collection<LeaseTerms> leases) {
        List<Row> visible = supplyRows.stream().filter(row -> !row.isAdminExcluded())
                .sorted(Comparator.comparingInt(SupplyRow::getDisplayOrder).thenComparing(SupplyRow::getId))
                .map(row -> new Row(row.getId(), row.getAnnouncementComplex().getSourceComplexName(),
                        row.getHousingTypeName(), row.getHousingTypeName(),
                        row.getAnnouncementComplex().soleComplex(),
                        row.getAnnouncementComplex().linkedComplexes(), row.getHousingType(), row.getExpectedMoveInMonth(), row.getSupplyCategory(),
                        row.getExclusiveArea(), row.getSupplyArea(), row.isAdminModified()))
                .toList();
        return new SupplySheet(visible,
                cells.stream().map(cell -> new Cell(cell.getId(), cell.getSupplyRow().getId(),
                        cell.getTarget().getLabel(), cell.getTarget().getApplicationCondition(),
                        cell.getTarget().getTargetGroups(), cell.getDisplayOrder(), cell.getTarget().getDisplayOrder()))
                        .toList(),
                quotas.stream().map(quota -> new Quota(quota.getId(), quota.getKind(), quota.getHouseholdCount(),
                        quota.getMembers().stream().map(SupplyRowTarget::getId).collect(Collectors.toSet()))).toList(),
                leases.stream().map(lease -> new Lease(lease.amounts(),
                        lease.getMembers().stream().map(SupplyRowTarget::getId).collect(Collectors.toSet()))).toList());
    }

    public static SupplySheet empty() {
        return new SupplySheet(List.of(), List.of(), List.of(), List.of());
    }

    /** 보이는 공급행을 공고문 순서로. */
    public List<Row> rows() {
        return rows;
    }

    /** 공급행의 칸(대상)을 공고문 순서로. */
    public List<Cell> cells(long rowId) {
        return cellsByRow.getOrDefault(rowId, List.of());
    }

    /** 멤버가 모두 이 행의 칸인 묶음의 합. 그런 묶음이 없으면 null이다. */
    public Integer rowCount(long rowId, Kind kind) {
        Integer total = null;
        for (Quota quota : quotas) {
            if (quota.kind() == kind && rowsOf(quota).equals(Set.of(rowId))) {
                total = (total == null ? 0 : total) + quota.count();
            }
        }
        return total;
    }

    /** 이 행이 다른 행과 함께 쓰는 모집수 묶음(병합된 수량 칸). */
    public Optional<Quota> sharedAcrossRows(long rowId, Kind kind) {
        return quotas.stream()
                .filter(quota -> quota.kind() == kind)
                .filter(quota -> {
                    Set<Long> memberRows = rowsOf(quota);
                    return memberRows.size() > 1 && memberRows.contains(rowId);
                })
                .findFirst();
    }

    /** 이 칸만 멤버인 묶음의 수(그 대상만의 수). 없으면 null이다. */
    public Integer ownCount(Cell cell, Kind kind) {
        Integer total = null;
        for (Quota quota : quotasOf(cell, kind)) {
            if (quota.members().size() == 1) {
                total = (total == null ? 0 : total) + quota.count();
            }
        }
        return total;
    }

    /**
     * 한 행 안에서 이 칸이 다른 칸과 함께 쓰는 수. 행의 모든 칸이 함께 쓰는 모집수는 행 모집수로 보이므로 여기에 넣지 않는다.
     * 예비자 수는 행 단위로 보이는 곳이 없으므로 모든 칸이 함께 써도 넣는다.
     */
    public Optional<Shared> sharedInRow(Cell cell, Kind kind) {
        long rowId = cell.rowId();
        int limit = kind == Kind.WINNER ? cells(rowId).size() : Integer.MAX_VALUE;
        return quotasOf(cell, kind).stream()
                .filter(quota -> quota.members().size() > 1 && quota.members().size() < limit)
                .filter(quota -> rowsOf(quota).equals(Set.of(rowId)))
                .findFirst()
                .map(quota -> new Shared(quota.id(), quota.count(), quota.members().stream().map(cellsById::get)
                        .sorted(CELL_ORDER).toList()));
    }

    /**
     * 이 칸이 든 가장 작은 묶음(멤버가 가장 적고, 같으면 먼저 만든 묶음)의 수. 그 칸만의 수가 있으면 그 수이고, 없으면 그 칸이 함께
     * 쓰는 수다. 칸이 든 묶음이 없으면 null이다.
     */
    public Integer smallestCount(Cell cell, Kind kind) {
        return quotasOf(cell, kind).stream().min(Comparator.comparingInt(quota -> quota.members().size()))
                .map(Quota::count).orElse(null);
    }

    public Optional<Lease> lease(Cell cell) {
        return Optional.ofNullable(leaseByCell.get(cell.id()));
    }

    /** 보이는 행의 칸을 하나라도 멤버로 가진 묶음을 한 번씩 더한다. 그런 묶음이 없으면 null이다. */
    public Integer total(Kind kind) {
        Set<Long> visible = rows.stream().map(Row::id).collect(Collectors.toSet());
        Integer total = null;
        for (Quota quota : quotas) {
            if (quota.kind() == kind && rowsOf(quota).stream().anyMatch(visible::contains)) {
                total = (total == null ? 0 : total) + quota.count();
            }
        }
        return total;
    }

    /**
     * 공고의 모집수 합계. 기관이 예비입주자 모집으로 분류하지 않았어도 공급표에 모집수가 하나도 없고 예비자 수만 있으면 예비입주자 모집이다.
     * 모집수도 예비자 수도 모르는 공급행이 있으면, 아는 수만 더해 전체처럼 보이지 않게 null이다.
     */
    public Integer recruitmentTotal(boolean classifiedAsWaitlist) {
        if (!countsEveryRow()) {
            return null;
        }
        Integer total = total(Kind.WINNER);
        return classifiedAsWaitlist || total == null ? waitlistTotal() : total;
    }

    private boolean countsEveryRow() {
        return rows.stream().allMatch(row -> cells(row.id()).stream().anyMatch(cell -> quotasByCell.containsKey(cell.id())));
    }

    /**
     * 예비입주자만 모집하는 공고의 모집수 합계. 공고문이 행마다 모집수나 예비자 수 가운데 하나만 적기도 해서, 모집수가 없는 행은 예비자
     * 수를 모집수로 센다. 둘 다 적은 행은 같은 사람을 두 번 세지 않게 모집수만 센다.
     */
    private Integer waitlistTotal() {
        List<Quota> reserveOnly = reserveOnlyQuotas();
        Integer total = total(Kind.WINNER);
        if (reserveOnly.isEmpty()) {
            return total;
        }
        return (total == null ? 0 : total) + reserveOnly.stream().mapToInt(Quota::count).sum();
    }

    /** 모집수가 없는 행에 적힌 예비자 수. */
    private List<Quota> reserveOnlyQuotas() {
        Set<Long> winnerRows = quotas.stream().filter(quota -> quota.kind() == Kind.WINNER)
                .flatMap(quota -> rowsOf(quota).stream()).collect(Collectors.toSet());
        Set<Long> reserveOnlyRows = rows.stream().map(Row::id).filter(id -> !winnerRows.contains(id))
                .collect(Collectors.toSet());
        return quotas.stream()
                .filter(quota -> quota.kind() == Kind.RESERVE
                        && rowsOf(quota).stream().anyMatch(reserveOnlyRows::contains))
                .toList();
    }

    /**
     * 모집수 합계({@code total}) 가운데 예비입주자로 모집하는 수. 모집수와 예비자 수가 같은 칸은 같은 사람을 두 번 적은 것이라 예비입주자
     * 모집이다. 모집수를 다른 칸과 함께 쓰는 칸은 바로 입주할 집을 모집하는 것이다. 모집수가 하나도 없거나 공고 전체가 예비입주자 모집이면 합계와 같고, 합계나 공급표를 모르면 null이다.
     */
    public Integer waitlistCount(boolean classifiedAsWaitlist, Integer total) {
        if (total == null || rows.stream().allMatch(row -> cells(row.id()).isEmpty())) {
            return null;
        }
        if (total(Kind.WINNER) == null || recruitsWaitlistOnly(classifiedAsWaitlist)) {
            return total;
        }
        int waitlist = 0;
        if (classifiedAsWaitlist) {
            // 예비입주자로 분류한 공고의 합계(waitlistTotal)에는 모집수가 없는 행의 예비자 수가 들어 있다.
            waitlist = reserveOnlyQuotas().stream().mapToInt(Quota::count).sum();
        }
        for (Row row : rows) {
            Integer count = rowCount(row.id(), Kind.WINNER);
            if (count != null && !cells(row.id()).isEmpty() && cells(row.id()).stream().allMatch(this::isWaitlist)) {
                waitlist += count;
            }
        }
        return waitlist;
    }

    /** 기관 분류는 틀릴 때가 있어 공급표가 다르게 말하면 공급표를 따른다. */
    private boolean recruitsWaitlistOnly(boolean classifiedAsWaitlist) {
        List<Cell> visible = rows.stream().flatMap(row -> cells(row.id()).stream()).toList();
        if (classifiedAsWaitlist) {
            return visible.stream().noneMatch(cell -> ownCount(cell, Kind.WINNER) != null
                    && ownCount(cell, Kind.RESERVE) != null && !sameOwnCounts(cell));
        }
        return visible.stream().allMatch(this::isWaitlist);
    }

    private boolean isWaitlist(Cell cell) {
        return ownCount(cell, Kind.RESERVE) != null && (quotasOf(cell, Kind.WINNER).isEmpty() || sameOwnCounts(cell));
    }

    private boolean sameOwnCounts(Cell cell) {
        return Objects.equals(ownCount(cell, Kind.WINNER), ownCount(cell, Kind.RESERVE));
    }

    private List<Quota> quotasOf(Cell cell, Kind kind) {
        return quotasByCell.getOrDefault(cell.id(), List.of()).stream()
                .filter(quota -> quota.kind() == kind)
                .toList();
    }

    private Set<Long> rowsOf(Quota quota) {
        return quota.members().stream().map(member -> cellsById.get(member).rowId()).collect(Collectors.toSet());
    }

    /**
     * 보이는 공급행 하나. 이름·면적은 화면에 보일 값으로, 공고 단지 이름과 행의 신청형 이름·면적이다. 원천 단지명·형명은 공개 응답의
     * 원문 칸이다. 단지는 공고 단지가 이은 단지다(공고↔단지 연결은 공고 단지로 정한다). complexes는 이은 단지 전부이고, complex는 한 곳만
     * 이었을 때 그 단지다. 여러 곳을 이은 행의 모집수와 금액은 그 단지들을 합친 것이라 단지 하나의 값으로 쓰지 않는다.
     */
    public record Row(long id, String sourceComplexName, String sourceHousingTypeName, String displayTypeName,
            HousingComplex complex, List<HousingComplex> complexes, HousingType housingType, YearMonth expectedMoveInMonth,
            SupplyCategory supplyCategory, BigDecimal exclusiveArea, BigDecimal supplyArea, boolean adminModified) {

        public Row {
            complexes = List.copyOf(complexes);
        }
    }

    /** 공급표 칸: 이 공급행의 이 공급대상. groups는 공급대상 분류다. */
    public record Cell(long id, long rowId, String label, String applicationCondition, List<SupplyTargetGroup> groups,
            int displayOrder, int targetOrder) {

        public Cell {
            groups = List.copyOf(groups);
        }

        public boolean everyone() {
            return AnnouncementSupplyTarget.EVERYONE.equals(label);
        }
    }

    /** 수량 묶음: 수와 그 수를 함께 쓰는 칸 ID들. */
    public record Quota(long id, Kind kind, int count, Set<Long> members) {

        public Quota {
            members = Set.copyOf(members);
        }
    }

    /** 임대조건: 금액 한 세트와 그 금액을 쓰는 칸 ID들. */
    public record Lease(LeaseTerms.Amounts amounts, Set<Long> members) {

        public Lease {
            members = Set.copyOf(members);
        }
    }

    /** 칸 여럿이 함께 쓰는 수와 그 칸들. */
    public record Shared(long quotaId, int count, List<Cell> members) {
    }
}
