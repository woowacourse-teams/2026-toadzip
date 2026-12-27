package com.toadzip.backend.announcement.home.service;

import com.toadzip.backend.announcement.home.dto.HomeList;
import com.toadzip.backend.datachange.exception.AdminDataInvalidException;
import com.toadzip.backend.housing.domain.BuildingType;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;

/**
 * 기관이 공고에 붙이는 공급주택목록 엑셀을 읽는다. 지역본부마다 열의 순서와 이름, 제목 행 수가 달라 자리로 읽지 않고 '주소' 칸이 있는 행을 머리글로
 * 삼아 열 이름으로 찾는다. 금액 열은 위 행에 병합된 이름(`청년 1순위`)으로 가른다.
 *
 * <p>모르는 값은 비워 둔다. 임대조건 칸에 `임대조건 산정중`처럼 금액 대신 글이 있으면 그 집의 금액이 없는 것이다. 든든전세처럼 제목이 전세이고 월임대료
 * 열이 없는 목록만 월세를 0원으로 읽는다. 읽지 못한 줄이나 시트, 어느 대상의 것인지 모르는 금액 열이 있으면
 * 그것만 빼지 않고 파일 전체를 거절한다. 집이나 금액이 조용히 빠진 공고가 공개되면 안 되기 때문이다.
 */
@Component
public class HomeListReader {

    private static final int GROUP_NAME_ROWS = 3;
    /** 금액 열 위에 있지만 대상을 가르지 않는 이름. */
    private static final Set<String> PLAIN_LEASE_TITLES = Set.of("임대조건", "기본임대조건", "주택정보", "공급주택", "비고");

    public HomeList read(byte[] file) {
        List<XlsxGrid> sheets = XlsxGrid.sheets(file).stream().filter(sheet -> !sheet.isEmpty()).toList();
        List<HomeList> found = sheets.stream().map(this::read).flatMap(Optional::stream).toList();
        if (found.isEmpty()) {
            throw new AdminDataInvalidException("주택목록을 찾지 못했습니다. '주소'와 '호' 열이 있는 시트가 필요합니다.");
        }
        if (found.size() > 1) {
            throw new AdminDataInvalidException("주택목록 시트가 여러 개입니다. 이 공고의 시트만 남겨 다시 올려 주세요.");
        }
        if (sheets.size() > 1) {
            throw new AdminDataInvalidException("읽지 못한 시트가 있습니다. '주소'와 '호' 열이 있는 주택목록 시트만 남겨 다시 올려 주세요.");
        }
        return found.getFirst();
    }

    private Optional<HomeList> read(XlsxGrid grid) {
        return grid.first(text -> compact(text).equals("주소")).flatMap(title -> {
            Header header = header(grid, grid.bottom(title.row(), title.column()), title.column());
            return header.column(Field.UNIT) == null ? Optional.empty() : Optional.of(homes(grid, header));
        });
    }

    private Header header(XlsxGrid grid, int row, int addressColumn) {
        Map<Field, Integer> fields = new EnumMap<>(Field.class);
        Map<String, Map<LeaseField, Integer>> leases = new LinkedHashMap<>();
        for (int column = 0; column < grid.columns(); column++) {
            String title = compact(grid.text(row, column));
            for (Field field : Field.values()) {
                if (field.titles.contains(title)) {
                    fields.putIfAbsent(field, column);
                }
            }
            for (LeaseField field : LeaseField.values()) {
                if (field.titles.contains(title)) {
                    String name = leaseTitle(grid, row, column, addressColumn);
                    Integer known = leases.computeIfAbsent(name, key -> new EnumMap<>(LeaseField.class)).putIfAbsent(field, column);
                    if (known != null && !grid.sameCell(row, known, column)) {
                        throw new AdminDataInvalidException((name + " " + title).strip()
                                + " 열이 두 개입니다. 신청 대상마다 이름을 다르게 적어 다시 올려 주세요.");
                    }
                }
            }
        }
        if (leases.keySet().stream().anyMatch(title -> title.length() > HomeList.MAX_NAME_LENGTH)) {
            throw new AdminDataInvalidException("금액 열의 이름은 " + HomeList.MAX_NAME_LENGTH + "자 이하여야 합니다.");
        }
        boolean rentless = leases.values().stream().noneMatch(columns -> columns.containsKey(LeaseField.RENT));
        boolean jeonse = rentless && grid.first(text -> text.contains("전세")).filter(title -> title.row() < row).isPresent();
        if (jeonse) {
            requireNoRentColumn(grid, row, addressColumn);
        }
        return new Header(row, fields, leases, jeonse);
    }

    /** 제목이 전세여도 월세를 받는 공고가 있다(신혼부부 매입임대Ⅱ 전세형). 이름을 알아보지 못한 임대료 열이 있으면 월세가 0원이 아니다. */
    private static void requireNoRentColumn(XlsxGrid grid, int row, int addressColumn) {
        for (int column = 0; column < grid.columns(); column++) {
            for (int above = row; above >= Math.max(0, row - GROUP_NAME_ROWS); above--) {
                String title = grid.text(above, column);
                boolean known = Stream.of(LeaseField.values()).anyMatch(field -> field.titles.contains(compact(title)));
                if (compact(title).contains("임대료") && !known && !title.equals(grid.text(above, addressColumn))) {
                    throw new AdminDataInvalidException("임대료 열의 이름을 알아보지 못했습니다: " + title.strip()
                            + ". 열 이름이면 '월임대료'로 고치고, 안내문이면 그 줄을 지운 뒤 다시 올려 주세요.");
                }
            }
        }
    }

    /** 금액 열 바로 위에 병합된 대상 이름. 대상을 가르지 않는 제목이거나 주소 열까지 걸친 문서 제목이면 이름이 없다. */
    private static String leaseTitle(XlsxGrid grid, int row, int column, int addressColumn) {
        String own = grid.text(row, column);
        for (int above = row - 1; above >= Math.max(0, row - GROUP_NAME_ROWS); above--) {
            String title = grid.text(above, column).replaceAll("\\s+", " ").strip();
            boolean plain = title.isEmpty() || title.startsWith("*") || title.startsWith("-") || title.startsWith("※")
                    || PLAIN_LEASE_TITLES.contains(compact(title));
            if (!plain && !grid.text(above, column).equals(own)
                    && !grid.text(above, column).equals(grid.text(above, addressColumn))) {
                return title;
            }
        }
        return "";
    }

    private HomeList homes(XlsxGrid grid, Header header) {
        List<String> leaseColumns = List.copyOf(header.leases().keySet());
        Map<BuildingAddress.Place, Integer> places = new LinkedHashMap<>();
        List<List<AddressedLine>> linesOf = new ArrayList<>();
        List<HomeList.Home> homes = new ArrayList<>();
        Set<List<Object>> seen = new HashSet<>();
        for (int row = header.row() + 1; row < grid.rows(); row++) {
            Line line = new Line(grid, header, row);
            if (line.text(Field.ADDRESS).isEmpty() && line.text(Field.UNIT).isEmpty()) {
                continue;
            }
            int sheetRow = row + 1;
            BuildingAddress address = BuildingAddress.parse(line.text(Field.ADDRESS), line.text(Field.REGION))
                    .orElseThrow(() -> new AdminDataInvalidException(sheetRow + "행: 도로명주소를 읽지 못했습니다."));
            String unit = withoutSuffix(line.text(Field.UNIT), "호");
            if (unit.isEmpty()) {
                throw new AdminDataInvalidException(sheetRow + "행: 호가 비어 있습니다.");
            }
            int building = places.computeIfAbsent(address.place(), key -> {
                linesOf.add(new ArrayList<>());
                return linesOf.size() - 1;
            });
            linesOf.get(building).add(new AddressedLine(line, address));
            String dong = line.text(Field.DONG).isEmpty() && address.dong() != null ? address.dong()
                    : withoutSuffix(line.text(Field.DONG), "동");
            if (!seen.add(List.of(building, dong, unit))) {
                throw new AdminDataInvalidException(sheetRow + "행: 같은 집이 두 번 있습니다("
                        + line.text(Field.ADDRESS) + " " + dong + " " + unit + "호).");
            }
            homes.add(storable(sheetRow, line.home(building, dong, unit, leaseColumns)));
            if (homes.size() > HomeList.MAX_HOMES) {
                throw new AdminDataInvalidException("한 공고의 집은 " + HomeList.MAX_HOMES + "채까지 저장합니다.");
            }
        }
        if (homes.isEmpty()) {
            throw new AdminDataInvalidException("주택목록에 집이 없습니다.");
        }
        boolean grouped = homes.stream().anyMatch(home -> home.group() != null);
        if (grouped && homes.stream().anyMatch(home -> home.group() == null)) {
            throw new AdminDataInvalidException("주택군이 비어 있는 집이 있습니다. 주택군을 채운 뒤 다시 올려 주세요.");
        }
        List<HomeList.Building> buildings = linesOf.stream().map(HomeListReader::building).toList();
        return new HomeList(homes.stream().map(HomeList.Home::group).filter(Objects::nonNull).distinct().toList(),
                leaseColumns, buildings, homes);
    }

    /** 저장할 수 없는 값은 건물을 고르기 전에 몇 행인지와 함께 알려 준다. */
    private static HomeList.Home storable(int sheetRow, HomeList.Home home) {
        if (home.group() != null && home.group().length() > HomeList.MAX_NAME_LENGTH) {
            throw new AdminDataInvalidException(sheetRow + "행: 주택군 이름은 " + HomeList.MAX_NAME_LENGTH + "자 이하여야 합니다.");
        }
        try {
            home.unit();
            return home;
        } catch (IllegalArgumentException exception) {
            throw new AdminDataInvalidException(sheetRow + "행: " + exception.getMessage());
        }
    }

    /** `201호`처럼 단위까지 적은 칸에서 단위를 뗀다. 화면이 단위를 붙인다. */
    private static String withoutSuffix(String value, String suffix) {
        return value.endsWith(suffix) ? value.substring(0, value.length() - suffix.length()).strip() : value;
    }

    /** 이름과 건물유형, 승강기는 이 건물의 줄이 처음 적은 값이다. 승강기는 줄마다 다르면 모르는 것으로 둔다. */
    private static HomeList.Building building(List<AddressedLine> lines) {
        BuildingAddress first = lines.getFirst().address();
        String name = lines.stream().map(line -> line.address().name()).filter(Objects::nonNull).findFirst()
                .orElse(first.place().road() + " " + first.place().number());
        Set<Boolean> elevators = lines.stream().map(line -> yes(line.line().text(Field.ELEVATOR))).flatMap(Optional::stream)
                .collect(Collectors.toSet());
        return new HomeList.Building(first.text(), name, buildingType(lines.getFirst().line().text(Field.HOUSING_KIND)),
                elevators.size() == 1 ? elevators.iterator().next() : null);
    }

    /** 목록의 주택유형 가운데 다가구·다세대·연립·도시형생활주택은 우리 분류에 없어 기타로 둔다. */
    private static BuildingType buildingType(String kind) {
        return switch (compact(kind)) {
            case "" -> null;
            case "아파트" -> BuildingType.APARTMENT;
            case "오피스텔" -> BuildingType.OFFICETEL;
            default -> BuildingType.ETC;
        };
    }

    private static Optional<Boolean> yes(String value) {
        return switch (compact(value).toUpperCase()) {
            case "Y", "O", "유", "있음" -> Optional.of(true);
            case "N", "X", "무", "없음" -> Optional.of(false);
            default -> Optional.empty();
        };
    }

    private static String compact(String value) {
        return value.replaceAll("\\s+", "").replaceAll("\\((?:㎡|원|m2)\\)$", "");
    }

    /** 집 정보 열과 기관이 쓰는 이름들. 이름은 공백과 끝의 단위를 뺀 것이다. */
    private enum Field {
        ADDRESS("주소"),
        /** 주소가 시·도부터 시작하지 않는 목록(제주)에서 앞에 붙일 시·도. */
        REGION("지역", "시도"),
        GROUP("주택군", "주택군이름", "모집단위(주택군)", "모집단위"),
        DONG("동", "동번호"),
        UNIT("호", "호수", "호번호"),
        UNIT_TYPE("공급형", "공급형(실사용면적)", "주택형"),
        GENDER("성별", "성별구분", "성병구분"),
        EXCLUSIVE_AREA("전용면적", "전용"),
        ROOMS("방수"),
        FLOOR("층수", "층"),
        ELEVATOR("승강기유무", "승강기"),
        HOUSING_KIND("주택유형");

        private final Set<String> titles;

        Field(String... titles) {
            this.titles = Set.of(titles);
        }
    }

    private enum LeaseField {
        DEPOSIT("임대보증금"),
        RENT("월임대료"),
        MAX_DEPOSIT("최대전환시임대보증금"),
        MIN_RENT("최대전환시월임대료"),
        NO_DEPOSIT("무보증월세여부"),
        NO_DEPOSIT_RENT("무보증전환임대료");

        private final Set<String> titles;

        LeaseField(String... titles) {
            this.titles = Set.of(titles);
        }
    }

    private record Header(int row, Map<Field, Integer> fields, Map<String, Map<LeaseField, Integer>> leases, boolean jeonse) {

        Integer column(Field field) {
            return fields.get(field);
        }
    }

    private record AddressedLine(Line line, BuildingAddress address) {
    }

    private record Line(XlsxGrid grid, Header header, int row) {

        String text(Field field) {
            Integer column = header.column(field);
            return column == null ? "" : grid.text(row, column).replaceAll("\\s+", " ").strip();
        }

        HomeList.Home home(int building, String dong, String unit, List<String> leaseColumns) {
            List<HomeList.Lease> leases = new ArrayList<>();
            for (int index = 0; index < leaseColumns.size(); index++) {
                lease(index, header.leases().get(leaseColumns.get(index))).ifPresent(leases::add);
            }
            return new HomeList.Home(blankToNull(text(Field.GROUP)), building, dong, unit,
                    blankToNull(text(Field.UNIT_TYPE)), area(), rooms(), blankToNull(text(Field.FLOOR)),
                    yes(text(Field.ELEVATOR)).orElse(null), gender(), leases);
        }

        private Optional<HomeList.Lease> lease(int index, Map<LeaseField, Integer> columns) {
            Function<LeaseField, BigDecimal> amount = field -> won(columns.get(field));
            // '무보증월세여부'가 N인 집의 전환임대료 칸에는 0이 적혀 있다. 무료가 아니라 고를 수 없다는 뜻이다.
            boolean noDeposit = !columns.containsKey(LeaseField.NO_DEPOSIT)
                    || yes(grid.text(row, columns.get(LeaseField.NO_DEPOSIT))).orElse(false);
            BigDecimal deposit = amount.apply(LeaseField.DEPOSIT);
            HomeList.Lease lease = new HomeList.Lease(index, deposit,
                    header.jeonse() && deposit != null ? BigDecimal.ZERO : amount.apply(LeaseField.RENT),
                    amount.apply(LeaseField.MAX_DEPOSIT), amount.apply(LeaseField.MIN_RENT),
                    noDeposit ? amount.apply(LeaseField.NO_DEPOSIT_RENT) : null);
            boolean empty = lease.rentalDeposit() == null && lease.monthlyRent() == null && lease.maxConvertedDeposit() == null
                    && lease.minConvertedMonthlyRent() == null && lease.noDepositMonthlyRent() == null;
            return empty ? Optional.empty() : Optional.of(lease);
        }

        /** 금액이 아닌 글(`임대조건 산정중`)이면 금액을 모른다. */
        private BigDecimal won(Integer column) {
            return column == null ? null : number(grid.text(row, column)).filter(value -> value.signum() >= 0)
                    .map(value -> value.setScale(0, RoundingMode.HALF_UP)).orElse(null);
        }

        private BigDecimal area() {
            // 엑셀 숫자에는 66.963999999999999처럼 계산 오차가 섞여 있다.
            return number(text(Field.EXCLUSIVE_AREA)).map(value -> value.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros())
                    .map(value -> value.scale() < 0 ? value.setScale(0) : value).filter(value -> value.signum() > 0).orElse(null);
        }

        private Integer rooms() {
            return Optional.of(text(Field.ROOMS)).filter(value -> value.matches("[0-9]{1,2}")).map(Integer::valueOf).orElse(null);
        }

        private String gender() {
            String value = text(Field.GENDER);
            return Set.of("", "-", "무관", "제한없음", "구분없음", "공용").contains(compact(value)) ? null : value;
        }

        private static Optional<BigDecimal> number(String value) {
            String digits = value.replace(",", "").strip();
            return digits.matches("[0-9]{1,18}(?:\\.[0-9]{1,40})?") ? Optional.of(new BigDecimal(digits)) : Optional.empty();
        }

        private static String blankToNull(String value) {
            return value.isEmpty() ? null : value;
        }
    }
}
