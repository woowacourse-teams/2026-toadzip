package com.toadzip.backend.announcement.home;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** 시트 하나짜리 xlsx를 만든다. 숫자는 숫자 칸으로, 글자는 공유 문자열 칸으로 쓰고 null은 빈 칸이다. */
public final class XlsxFixture {

    private final List<Object[]> rows = new ArrayList<>();
    private final List<String> merged = new ArrayList<>();

    public static XlsxFixture sheet() {
        return new XlsxFixture();
    }

    public XlsxFixture row(Object... cells) {
        rows.add(cells);
        return this;
    }

    /** 엑셀 범위 표기(`G1:H1`)로 칸을 병합한다. */
    public XlsxFixture merge(String range) {
        merged.add(range);
        return this;
    }

    public byte[] bytes() {
        return bytes(null);
    }

    public byte[] bytes(String secondSheet) {
        List<String> shared = new ArrayList<>();
        StringBuilder sheet = new StringBuilder("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>");
        for (int row = 0; row < rows.size(); row++) {
            sheet.append("<row r=\"").append(row + 1).append("\">");
            for (int column = 0; column < rows.get(row).length; column++) {
                Object value = rows.get(row)[column];
                String reference = (char) ('A' + column) + String.valueOf(row + 1);
                if (value instanceof Number) {
                    sheet.append("<c r=\"").append(reference).append("\"><v>").append(value).append("</v></c>");
                } else if (value != null) {
                    sheet.append("<c r=\"").append(reference).append("\" t=\"s\"><v>").append(shared.size()).append("</v></c>");
                    shared.add(value.toString());
                }
            }
            sheet.append("</row>");
        }
        sheet.append("</sheetData><mergeCells>");
        merged.forEach(range -> sheet.append("<mergeCell ref=\"").append(range).append("\"/>"));
        sheet.append("</mergeCells></worksheet>");
        StringBuilder strings = new StringBuilder("<sst xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">");
        shared.forEach(value -> strings.append("<si><t>").append(value.replace("&", "&amp;").replace("<", "&lt;")).append("</t></si>"));
        return zip(sheet.toString(), strings.append("</sst>").toString(), secondSheet);
    }

    public static byte[] zip(String sheet, String sharedStrings) {
        return zip(sheet, sharedStrings, null);
    }

    /** 둘째 시트가 있는 파일. 둘째 시트는 글자를 시트 안에 적은 XML이다. */
    public static byte[] zip(String sheet, String sharedStrings, String secondSheet) {
        try (ByteArrayOutputStream file = new ByteArrayOutputStream(); ZipOutputStream zip = new ZipOutputStream(file)) {
            write(zip, "xl/sharedStrings.xml", sharedStrings);
            write(zip, "xl/worksheets/sheet1.xml", sheet);
            if (secondSheet != null) {
                write(zip, "xl/worksheets/sheet2.xml", secondSheet);
            }
            zip.finish();
            return file.toByteArray();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private static void write(ZipOutputStream zip, String name, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}
