package com.toadzip.backend.ingest.kapt.repository;

import com.toadzip.backend.ingest.kapt.domain.KaptBasicInfo;
import com.toadzip.backend.ingest.kapt.domain.KaptInitialComplex;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.YearMonth;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * K-apt 자료실이 매주 올리는 단지 기본정보·면적정보·관리비정보 엑셀에서 뽑아 둔 값. 탭으로 나눈 열은 단지 코드, 도로명주소, 세대수,
 * 전용면적 합계와 달마다 공용관리비 합계다. 기본정보가 빠진 단지는 넣지 않았다.
 */
@Component
@RequiredArgsConstructor
public class KaptInitialData {

    private static final String SEPARATOR = "\t";
    private static final int FIRST_MONTH = 4;

    private final KaptProperties properties;

    public List<KaptInitialComplex> read() {
        try {
            List<String> lines = properties.initialData().getContentAsString(StandardCharsets.UTF_8)
                    .lines().toList();
            List<YearMonth> months = Arrays.stream(lines.getFirst().split(SEPARATOR)).skip(FIRST_MONTH)
                    .map(YearMonth::parse).toList();
            return lines.stream().skip(1).map(line -> complex(List.of(line.split(SEPARATOR, -1)), months)).toList();
        }
        catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private static KaptInitialComplex complex(List<String> columns, List<YearMonth> months) {
        Map<YearMonth, Long> commonTotals = new HashMap<>();
        for (int index = 0; index < months.size(); index++) {
            String total = columns.get(FIRST_MONTH + index);
            if (!total.isEmpty()) {
                commonTotals.put(months.get(index), Long.valueOf(total));
            }
        }
        return new KaptInitialComplex(columns.get(0),
                new KaptBasicInfo(columns.get(1), Integer.parseInt(columns.get(2)), new BigDecimal(columns.get(3))),
                commonTotals);
    }
}
