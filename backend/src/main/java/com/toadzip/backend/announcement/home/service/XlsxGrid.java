package com.toadzip.backend.announcement.home.service;

import com.toadzip.backend.datachange.exception.AdminDataInvalidException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipInputStream;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/**
 * xlsx 시트 하나를 글자 칸의 표로 읽는다. 병합한 칸은 병합 범위의 모든 칸이 같은 값을 갖는다. 수식은 저장된 결과값을 쓴다. 숫자 칸은 지수 표기 없이
 * 적는다.
 *
 * <p>관리자가 올린 파일이라 그대로 믿지 않는다. DTD와 외부 엔티티를 읽지 않고, 풀었을 때의 크기와 칸·병합 수, 숫자의 자릿수를 제한한다.
 */
final class XlsxGrid {

    private static final long MAX_INFLATED_BYTES = 60L * 1024 * 1024;
    private static final int MAX_ENTRIES = 2_000;
    private static final int MAX_ROWS = 20_000;
    private static final int MAX_COLUMNS = 200;
    private static final int MAX_MERGED = 10_000;
    /** 엑셀이 저장하는 숫자는 유효숫자가 17자리다. 자릿수가 이보다 훨씬 길면 계산하는 데에만 오래 걸린다. */
    private static final int MAX_NUMBER_LENGTH = 64;
    private static final String SHARED_STRINGS = "xl/sharedStrings.xml";
    private static final String SHEETS = "xl/worksheets/sheet";

    /** 행 번호(0부터) → 열 번호(0부터) → 글자. 빈 칸은 없다. */
    private final TreeMap<Integer, TreeMap<Integer, String>> cells;
    private final List<Range> merged;
    private final int columns;

    private XlsxGrid(TreeMap<Integer, TreeMap<Integer, String>> cells, List<Range> merged) {
        this.cells = cells;
        this.merged = merged;
        this.columns = cells.values().stream().mapToInt(TreeMap::lastKey).max().orElse(-1) + 1;
    }

    /** 파일의 시트를 번호 순서로 모두 읽는다. */
    static List<XlsxGrid> sheets(byte[] file) {
        Map<String, byte[]> parts = parts(file);
        try {
            List<String> shared = parts.containsKey(SHARED_STRINGS) ? sharedStrings(parts.get(SHARED_STRINGS)) : List.of();
            Map<Integer, byte[]> ordered = new TreeMap<>();
            parts.forEach((name, content) -> {
                if (name.startsWith(SHEETS)) {
                    ordered.put(Integer.parseInt(name.substring(SHEETS.length(), name.length() - ".xml".length())), content);
                }
            });
            if (ordered.isEmpty()) {
                throw unreadable(null);
            }
            List<XlsxGrid> sheets = new ArrayList<>();
            for (byte[] sheet : ordered.values()) {
                sheets.add(sheet(sheet, shared));
            }
            return List.copyOf(sheets);
        } catch (XMLStreamException exception) {
            throw unreadable(exception);
        }
    }

    /** 이 칸의 글자. 비었으면 빈 글자다. 병합 범위 안이면 병합한 칸의 값이다. */
    String text(int row, int column) {
        String own = stored(row, column);
        if (own != null) {
            return own;
        }
        return merged.stream().filter(range -> range.contains(row, column)).findFirst()
                .map(range -> stored(range.top(), range.left())).orElse("");
    }

    private String stored(int row, int column) {
        TreeMap<Integer, String> line = cells.get(row);
        return line == null ? null : line.get(column);
    }

    /** 글자가 조건에 맞는 첫 칸. 위에서 아래로, 왼쪽에서 오른쪽으로 찾는다. 병합한 칸은 왼쪽 위 칸이다. */
    Optional<Position> first(Predicate<String> condition) {
        return cells.entrySet().stream().flatMap(line -> line.getValue().entrySet().stream()
                .filter(cell -> condition.test(cell.getValue()))
                .map(cell -> new Position(line.getKey(), cell.getKey()))).findFirst();
    }

    /** 이 칸이 든 병합 범위의 마지막 행. 병합하지 않은 칸은 그 행이다. */
    int bottom(int row, int column) {
        return merged.stream().filter(range -> range.contains(row, column)).findFirst().map(Range::bottom).orElse(row);
    }

    /** 한 행의 두 칸이 병합한 칸 하나인지. */
    boolean sameCell(int row, int one, int other) {
        return merged.stream().anyMatch(range -> range.contains(row, one) && range.contains(row, other));
    }

    boolean isEmpty() {
        return cells.isEmpty();
    }

    int rows() {
        return cells.isEmpty() ? 0 : cells.lastKey() + 1;
    }

    int columns() {
        return columns;
    }

    /** 필요한 XML만 크기를 재며 푼다. */
    private static Map<String, byte[]> parts(byte[] file) {
        Map<String, byte[]> parts = new HashMap<>();
        long inflated = 0;
        int entries = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(file))) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (++entries > MAX_ENTRIES) {
                    throw tooLarge();
                }
                boolean needed = entry.getName().equals(SHARED_STRINGS)
                        || entry.getName().matches("xl/worksheets/sheet[0-9]{1,4}\\.xml");
                ByteArrayOutputStream content = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                for (int read = zip.read(buffer); read >= 0; read = zip.read(buffer)) {
                    inflated += read;
                    if (inflated > MAX_INFLATED_BYTES) {
                        throw tooLarge();
                    }
                    if (needed) {
                        content.write(buffer, 0, read);
                    }
                }
                if (needed) {
                    parts.put(entry.getName(), content.toByteArray());
                }
            }
        } catch (ZipException exception) {
            throw unreadable(exception);
        } catch (IOException exception) {
            throw unreadable(exception);
        }
        return parts;
    }

    private static List<String> sharedStrings(byte[] xml) throws XMLStreamException {
        List<String> strings = new ArrayList<>();
        XMLStreamReader reader = reader(xml);
        StringBuilder current = null;
        while (reader.hasNext()) {
            int event = reader.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                switch (reader.getLocalName()) {
                    case "si" -> current = new StringBuilder();
                    case "t" -> current = append(current, reader.getElementText());
                    // 일본어 읽는 법(rPh) 안의 글자는 칸의 값이 아니다.
                    case "rPh" -> skip(reader);
                    default -> { }
                }
            } else if (event == XMLStreamConstants.END_ELEMENT && reader.getLocalName().equals("si")) {
                strings.add(String.valueOf(current));
            }
        }
        return strings;
    }

    private static XlsxGrid sheet(byte[] xml, List<String> shared) throws XMLStreamException {
        TreeMap<Integer, TreeMap<Integer, String>> cells = new TreeMap<>();
        List<Range> merged = new ArrayList<>();
        XMLStreamReader reader = reader(xml);
        while (reader.hasNext()) {
            if (reader.next() != XMLStreamConstants.START_ELEMENT) {
                continue;
            }
            if (reader.getLocalName().equals("c")) {
                Position position = Position.of(reader.getAttributeValue(null, "r"));
                String value = cell(reader, shared);
                if (!value.isBlank()) {
                    cells.computeIfAbsent(position.row(), key -> new TreeMap<>()).put(position.column(), value);
                }
            } else if (reader.getLocalName().equals("mergeCell")) {
                merged.add(Range.of(reader.getAttributeValue(null, "ref")));
                if (merged.size() > MAX_MERGED) {
                    throw tooLarge();
                }
            }
        }
        return new XlsxGrid(cells, merged);
    }

    /** {@code <c>}에서 시작해 그 끝까지 읽는다. */
    private static String cell(XMLStreamReader reader, List<String> shared) throws XMLStreamException {
        String type = reader.getAttributeValue(null, "t");
        StringBuilder inline = null;
        String raw = "";
        while (reader.hasNext()) {
            int event = reader.next();
            if (event == XMLStreamConstants.END_ELEMENT && reader.getLocalName().equals("c")) {
                break;
            }
            if (event == XMLStreamConstants.START_ELEMENT && reader.getLocalName().equals("v")) {
                raw = reader.getElementText();
            } else if (event == XMLStreamConstants.START_ELEMENT && reader.getLocalName().equals("t")) {
                inline = append(inline, reader.getElementText());
            }
        }
        if (inline != null) {
            return inline.toString();
        }
        if ("s".equals(type)) {
            return shared(shared, raw);
        }
        if (type == null || "n".equals(type)) {
            return number(raw);
        }
        // 수식 오류(#N/A)는 값이 아니다.
        return "e".equals(type) ? "" : raw;
    }

    private static String shared(List<String> shared, String index) {
        try {
            return shared.get(Integer.parseInt(index.strip()));
        } catch (NumberFormatException | IndexOutOfBoundsException exception) {
            throw unreadable(exception);
        }
    }

    private static String number(String raw) {
        if (raw.isBlank()) {
            return "";
        }
        if (raw.length() > MAX_NUMBER_LENGTH) {
            throw unreadable(null);
        }
        try {
            BigDecimal value = new BigDecimal(raw.strip());
            // 지수가 크면 풀어 쓴 글자가 메모리를 다 쓴다. 자릿수 차는 int를 넘을 수 있다.
            long digits = (long) value.precision() - value.scale();
            return digits > MAX_NUMBER_LENGTH || value.scale() > MAX_NUMBER_LENGTH ? raw : value.toPlainString();
        } catch (NumberFormatException exception) {
            throw unreadable(exception);
        }
    }

    private static StringBuilder append(StringBuilder current, String text) {
        return (current == null ? new StringBuilder() : current).append(text);
    }

    private static void skip(XMLStreamReader reader) throws XMLStreamException {
        int depth = 1;
        while (depth > 0) {
            int event = reader.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                depth++;
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                depth--;
            }
        }
    }

    private static XMLStreamReader reader(byte[] xml) throws XMLStreamException {
        XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        factory.setProperty(XMLInputFactory.IS_COALESCING, true);
        InputStream content = new ByteArrayInputStream(xml);
        return factory.createXMLStreamReader(content);
    }

    private static AdminDataInvalidException unreadable(Exception cause) {
        var exception = new AdminDataInvalidException("엑셀(xlsx) 파일을 읽지 못했습니다. xls 파일이면 xlsx로 저장해 다시 올려 주세요.");
        if (cause != null) {
            exception.addSuppressed(cause);
        }
        return exception;
    }

    private static AdminDataInvalidException tooLarge() {
        return new AdminDataInvalidException("엑셀 파일이 너무 큽니다. 주택목록 시트만 남겨 다시 올려 주세요.");
    }

    record Position(int row, int column) {

        static Position of(String reference) {
            int column = 0;
            int index = 0;
            String value = reference == null ? "" : reference;
            while (index < value.length() && value.charAt(index) >= 'A' && value.charAt(index) <= 'Z' && index < 4) {
                column = column * 26 + value.charAt(index++) - 'A' + 1;
            }
            String row = value.substring(index);
            if (column == 0 || !row.matches("[0-9]{1,7}")) {
                throw unreadable(null);
            }
            if (Integer.parseInt(row) > MAX_ROWS || column > MAX_COLUMNS) {
                throw tooLarge();
            }
            return new Position(Integer.parseInt(row) - 1, column - 1);
        }
    }

    private record Range(int top, int left, int bottom, int right) {

        static Range of(String reference) {
            String[] corners = String.valueOf(reference).split(":");
            Position first = Position.of(corners[0]);
            Position last = Position.of(corners[corners.length - 1]);
            return new Range(first.row(), first.column(), last.row(), last.column());
        }

        boolean contains(int row, int column) {
            return row >= top && row <= bottom && column >= left && column <= right;
        }
    }
}
