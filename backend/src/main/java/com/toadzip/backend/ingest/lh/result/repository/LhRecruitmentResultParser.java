package com.toadzip.backend.ingest.lh.result.repository;

import com.toadzip.backend.announcement.result.domain.Cutline;
import com.toadzip.backend.announcement.result.domain.PurchasedRentalProgram;
import com.toadzip.backend.announcement.result.domain.RecruitmentPlace;
import com.toadzip.backend.announcement.result.domain.RecruitmentResult;
import com.toadzip.backend.ingest.collection.repository.external.ExternalDataRequestException;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * LH 매입임대 당첨자·예비자 커트라인 CSV를 읽는다. 표 하나를 통째로 바꿔 넣으므로, 읽지 못하는 줄이 하나라도 있으면 전체를 받지 않는다.
 */
@Component
public class LhRecruitmentResultParser {

    private static final List<String> HEADER = List.of("지역본부", "임대유형", "공고명", "공고일", "지자체_시도명", "지자체_시군구", "주택군",
            "공급호수", "모집인원", "신청건수", "발표일", "당첨자 최저순위", "당첨자 최저점수", "예비자 최저순위", "예비자 최저점수");
    private static final Map<String, PurchasedRentalProgram> PROGRAMS = Map.of(
            "청년매입임대", PurchasedRentalProgram.YOUTH,
            "신혼·신생아매입임대", PurchasedRentalProgram.NEWLYWED,
            "신혼·신생아매입임대Ⅱ(전세형)", PurchasedRentalProgram.NEWLYWED_JEONSE,
            "든든전세주택", PurchasedRentalProgram.SECURE_JEONSE);
    private static final String BYTE_ORDER_MARK = "\uFEFF";

    public List<RecruitmentResult> parse(String csv) {
        List<String> lines = csv.replace(BYTE_ORDER_MARK, "").lines().filter(line -> !line.isBlank()).toList();
        if (lines.size() < 2 || !cells(lines.getFirst()).equals(HEADER)) {
            throw new ExternalDataRequestException("LH 모집 결과 파일의 열이 바뀌었거나 내용이 없습니다.");
        }
        return lines.stream().skip(1).map(LhRecruitmentResultParser::result).toList();
    }

    private static RecruitmentResult result(String line) {
        List<String> cells = cells(line);
        if (cells.size() != HEADER.size()) {
            throw unreadable(line, null);
        }
        try {
            return new RecruitmentResult(program(cells.get(1)), required(cells.get(2)), LocalDate.parse(cells.get(3)),
                    new RecruitmentPlace(required(cells.get(4)), required(cells.get(5))), required(cells.get(6)),
                    Integer.parseInt(cells.get(7)), Integer.parseInt(cells.get(8)), Integer.parseInt(cells.get(9)),
                    LocalDate.parse(cells.get(10)), cutline(cells.get(11), cells.get(12)),
                    cutline(cells.get(13), cells.get(14)));
        }
        catch (IllegalArgumentException | DateTimeException exception) {
            throw unreadable(line, exception);
        }
    }

    private static PurchasedRentalProgram program(String name) {
        PurchasedRentalProgram program = PROGRAMS.get(name);
        if (program == null) {
            throw new IllegalArgumentException("모르는 임대유형입니다: " + name);
        }
        return program;
    }

    private static String required(String value) {
        if (value.isBlank()) {
            throw new IllegalArgumentException("비어 있으면 안 되는 칸입니다.");
        }
        return value;
    }

    private static Cutline cutline(String rank, String score) {
        if (rank.isBlank()) {
            return null;
        }
        if (score.isBlank()) {
            return new Cutline(rank, null);
        }
        return new Cutline(rank, Integer.valueOf(score));
    }

    /** 공고명에 쉼표가 있으면 큰따옴표로 묶여 있다. 줄바꿈이 든 칸은 없다. */
    private static List<String> cells(String line) {
        List<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int index = 0; index < line.length(); index++) {
            char character = line.charAt(index);
            if (character == '"') {
                quoted = !quoted;
                continue;
            }
            if (character == ',' && !quoted) {
                cells.add(cell.toString().strip());
                cell.setLength(0);
                continue;
            }
            cell.append(character);
        }
        cells.add(cell.toString().strip());
        return cells;
    }

    private static ExternalDataRequestException unreadable(String line, RuntimeException cause) {
        String message = "LH 모집 결과 파일에 읽을 수 없는 줄이 있습니다: " + line.substring(0, Math.min(line.length(), 120));
        return new ExternalDataRequestException(message, cause);
    }
}
