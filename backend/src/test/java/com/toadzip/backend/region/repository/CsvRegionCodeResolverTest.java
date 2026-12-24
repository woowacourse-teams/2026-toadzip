package com.toadzip.backend.region.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;

class CsvRegionCodeResolverTest {

    @Test
    void 시도는_행정안전부_나열순서로_정렬하여_강원과_전북을_제주보다_앞에_둔다() {
        CsvRegionCodeResolver resolver = resolver(
                "50110,제주특별자치도,제주시,제주특별자치도 제주시",
                "51110,강원특별자치도,춘천시,강원특별자치도 춘천시",
                "43110,충청북도,청주시,충청북도 청주시",
                "52110,전북특별자치도,전주시,전북특별자치도 전주시",
                "47110,경상북도,포항시,경상북도 포항시"
        );
        assertEquals(List.of("51", "43", "52", "47", "50"), resolver.findByKeyword("").stream()
                .map(RegionSearchResult::regionCode).filter(code -> code.length() == 2).toList());
    }

    @Test
    void 공식_카탈로그에서_읍면동을_전체_지역명으로_검색한다() {
        CsvRegionCodeResolver resolver = new CsvRegionCodeResolver(
                new ClassPathResource("region/regions.csv"),
                new ClassPathResource("region/region-code-aliases.csv"));
        assertTrue(resolver.findByKeyword("청운동").stream().anyMatch(region ->
                region.regionCode().equals("1111010100")
                        && region.displayName().equals("서울특별시 종로구 청운동")));
        assertTrue(resolver.filterCodes("1111010100").orElseThrow().contains("1111010100"));
        assertTrue(resolver.filterCodes("1111010199").isEmpty());
        assertEquals(Set.of("1221010100", "2911010100"), resolver.filterCodes("1221010100").orElseThrow());
        assertEquals(resolver.filterCodes("1221010100"), resolver.filterCodes("2911010100"));
    }

    private static final String HEADER = "regionCode,sido,sigungu,name";
    private static final String ALIAS_HEADER = "legacyRegionCode,currentRegionCode";
    private static final String SOURCE_METADATA =
            "# source=https://www.mois.go.kr/frt/bbs/type001/commonSelectBoardArticle.do"
                    + "?bbsId=BBSMSTR_000000000052&nttId=127039";
    private static final String EFFECTIVE_DATE_METADATA = "# effectiveDate=2026-07-01";

    @Test
    void 시도명으로_검색하면_시도_전체가_먼저이고_소속_시군구가_코드순으로_이어진다() {
        CsvRegionCodeResolver resolver = resolver(
                "11140,서울특별시,중구,서울특별시 중구",
                "11110,서울특별시,종로구,서울특별시 종로구",
                "26110,부산광역시,중구,부산광역시 중구"
        );

        assertEquals(List.of(
                new RegionSearchResult("11", "서울특별시", null, "서울특별시 전체"),
                new RegionSearchResult("11110", "서울특별시", "종로구", "서울특별시 종로구"),
                new RegionSearchResult("11140", "서울특별시", "중구", "서울특별시 중구")
        ), resolver.findByKeyword("서울"));
    }

    @Test
    void 중복된_시군구명은_시도별_전체_표시명으로_구분한다() {
        CsvRegionCodeResolver resolver = resolver(
                "11140,서울특별시,중구,서울특별시 중구",
                "26110,부산광역시,중구,부산광역시 중구"
        );

        assertEquals(List.of(
                new RegionSearchResult("11140", "서울특별시", "중구", "서울특별시 중구"),
                new RegionSearchResult("26110", "부산광역시", "중구", "부산광역시 중구")
        ), resolver.findByKeyword("중구"));
    }

    @Test
    void 전체_표시명으로도_시군구를_검색한다() {
        CsvRegionCodeResolver resolver = resolver("11140,서울특별시,중구,서울특별시 중구");

        assertEquals(List.of(
                new RegionSearchResult("11140", "서울특별시", "중구", "서울특별시 중구")
        ), resolver.findByKeyword("서울특별시 중구"));
    }

    @Test
    void 퍼센트와_밑줄은_와일드카드가_아닌_문자로_검색한다() {
        CsvRegionCodeResolver resolver = resolver(
                "11110,서울%특별시,중_구,서울%특별시 중_구",
                "11140,서울특별시,중구,서울특별시 중구"
        );

        assertEquals(List.of(
                new RegionSearchResult("11", "서울%특별시", null, "서울%특별시 전체"),
                new RegionSearchResult("11110", "서울%특별시", "중_구", "서울%특별시 중_구")
        ), resolver.findByKeyword("%"));
        assertEquals(List.of(
                new RegionSearchResult("11110", "서울%특별시", "중_구", "서울%특별시 중_구")
        ), resolver.findByKeyword("_"));
    }

    @Test
    void 일치하는_지역이_없으면_빈_목록을_반환한다() {
        CsvRegionCodeResolver resolver = resolver("11140,서울특별시,중구,서울특별시 중구");

        assertEquals(List.of(), resolver.findByKeyword("제주"));
    }

    @Test
    void 전체라는_표시용_문구만으로는_시도_전체를_검색하지_않는다() {
        CsvRegionCodeResolver resolver = resolver("11140,서울특별시,중구,서울특별시 중구");

        assertEquals(List.of(), resolver.findByKeyword("전체"));
    }

    @Test
    void 세종은_시도_전체와_동일한_이름의_시군구를_서로_구분한다() {
        CsvRegionCodeResolver resolver = resolver(
                "36110,세종특별자치시,세종특별자치시,세종특별자치시"
        );

        assertEquals(List.of(
                new RegionSearchResult("36", "세종특별자치시", null, "세종특별자치시 전체"),
                new RegionSearchResult("36110", "세종특별자치시", "세종특별자치시", "세종특별자치시")
        ), resolver.findByKeyword("세종특별자치시"));
    }

    @Test
    void 검색_결과에는_별칭이_아닌_정본_지역코드만_포함한다() {
        CsvRegionCodeResolver resolver = resolverWithContentsAndAliases(
                HEADER + "\n12210,전남광주통합특별시,동구,전남광주통합특별시 동구",
                ALIAS_HEADER + "\n29110,12210"
        );

        assertEquals(List.of(
                new RegionSearchResult("12", "전남광주통합특별시", null, "전남광주통합특별시 전체"),
                new RegionSearchResult("12210", "전남광주통합특별시", "동구", "전남광주통합특별시 동구")
        ), resolver.findByKeyword("전남광주"));
    }

    @Test
    void 검색_결과는_수정할수_없는_목록이다() {
        CsvRegionCodeResolver resolver = resolver("11140,서울특별시,중구,서울특별시 중구");

        List<RegionSearchResult> results = resolver.findByKeyword("서울");

        assertThrows(UnsupportedOperationException.class, () -> results.add(
                new RegionSearchResult("99999", "테스트", "테스트", "테스트")
        ));
    }

    @Test
    void 검색_결과는_입력행의_순서와_관계없이_안정적으로_정렬된다() {
        CsvRegionCodeResolver resolver = resolver(
                "26140,부산광역시,서구,부산광역시 서구",
                "11140,서울특별시,중구,서울특별시 중구",
                "26110,부산광역시,중구,부산광역시 중구",
                "11110,서울특별시,종로구,서울특별시 종로구"
        );

        assertEquals(List.of(
                new RegionSearchResult("11", "서울특별시", null, "서울특별시 전체"),
                new RegionSearchResult("11110", "서울특별시", "종로구", "서울특별시 종로구"),
                new RegionSearchResult("11140", "서울특별시", "중구", "서울특별시 중구"),
                new RegionSearchResult("26", "부산광역시", null, "부산광역시 전체"),
                new RegionSearchResult("26110", "부산광역시", "중구", "부산광역시 중구"),
                new RegionSearchResult("26140", "부산광역시", "서구", "부산광역시 서구")
        ), resolver.findByKeyword("시"));
    }

    @Test
    void 현재와_과거_시도코드는_같은_동등코드_집합으로_해석한다() {
        CsvRegionCodeResolver resolver = resolverWithContentsAndAliases(
                HEADER + "\n12210,전남광주통합특별시,동구,전남광주통합특별시 동구",
                ALIAS_HEADER + "\n29110,12210\n46110,12210"
        );

        Set<String> expected = Set.of("12", "29", "46");
        assertEquals(expected, resolver.equivalentProvinceCodes("12").orElseThrow());
        assertEquals(expected, resolver.equivalentProvinceCodes("29").orElseThrow());
        assertEquals(expected, resolver.equivalentProvinceCodes("46").orElseThrow());
    }

    @Test
    void 정본이나_과거_시도코드로_등록되지_않은_값은_해석하지_않는다() {
        CsvRegionCodeResolver resolver = resolverWithContentsAndAliases(
                HEADER + "\n12210,전남광주통합특별시,동구,전남광주통합특별시 동구",
                ALIAS_HEADER + "\n29110,12210"
        );

        assertTrue(resolver.equivalentProvinceCodes("1").isEmpty());
        assertTrue(resolver.equivalentProvinceCodes("123").isEmpty());
        assertTrue(resolver.equivalentProvinceCodes("aa").isEmpty());
        assertTrue(resolver.equivalentProvinceCodes("99").isEmpty());
    }

    @Test
    void 동등_시도코드_집합은_수정할수_없다() {
        CsvRegionCodeResolver resolver = resolverWithContentsAndAliases(
                HEADER + "\n12210,전남광주통합특별시,동구,전남광주통합특별시 동구",
                ALIAS_HEADER + "\n29110,12210"
        );

        Set<String> provinceCodes = resolver.equivalentProvinceCodes("12").orElseThrow();

        assertThrows(UnsupportedOperationException.class, () -> provinceCodes.add("46"));
    }

    @Test
    void 정본_시도코드와_같은_과거_접두어는_동등코드로_승격하지_않는다() {
        CsvRegionCodeResolver resolver = resolverWithContentsAndAliases(
                HEADER + "\n12210,전남광주통합특별시,동구,전남광주통합특별시 동구"
                        + "\n29110,광역시,중구,광역시 중구",
                ALIAS_HEADER + "\n29140,12210"
        );

        assertEquals(Set.of("12"), resolver.equivalentProvinceCodes("12").orElseThrow());
        assertEquals(Set.of("29"), resolver.equivalentProvinceCodes("29").orElseThrow());
    }

    @Test
    void 정본_시도와_겹치는_과거_접두어의_지역은_다른_시도_필터에_섞지_않는다() {
        CsvRegionCodeResolver resolver = resolverWithContentsAndAliases(
                HEADER + "\n12210,전남광주통합특별시,동구,전남광주통합특별시 동구"
                        + "\n29110,광역시,중구,광역시 중구",
                ALIAS_HEADER + "\n29140,12210"
        );

        assertEquals(Set.of("12210", "29140"), resolver.filterCodes("12").orElseThrow());
        assertEquals(Set.of("29110"), resolver.filterCodes("29").orElseThrow());
    }

    @Test
    void 하나의_과거_시도코드가_여러_현재_시도코드에_매핑되면_초기화에_실패한다() {
        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> resolverWithContentsAndAliases(
                        HEADER + "\n12210,전남광주통합특별시,동구,전남광주통합특별시 동구"
                                + "\n26110,부산광역시,중구,부산광역시 중구",
                        ALIAS_HEADER + "\n29110,12210\n29140,26110"
                )
        );

        assertTrue(exception.getMessage().contains("29"));
        assertTrue(exception.getMessage().contains("multiple"));
    }

    @Test
    void 시도코드와_시군구코드가_일치하면_공식_지역명을_반환한다() {
        CsvRegionCodeResolver resolver = resolver("11140,서울특별시,중구,서울특별시 중구");

        assertEquals("서울특별시 중구", resolver.resolve("11", "11140").orElseThrow());
    }

    @Test
    void 알수없는_시군구코드는_빈_결과를_반환한다() {
        CsvRegionCodeResolver resolver = resolver("11140,서울특별시,중구,서울특별시 중구");

        assertTrue(resolver.resolve("11", "99999").isEmpty());
    }

    @Test
    void 시도코드와_시군구코드의_앞자리가_다르면_빈_결과를_반환한다() {
        CsvRegionCodeResolver resolver = resolver("11140,서울특별시,중구,서울특별시 중구");

        assertTrue(resolver.resolve("26", "11140").isEmpty());
    }

    @Test
    void 시도코드가_두자리_숫자가_아니면_빈_결과를_반환한다() {
        CsvRegionCodeResolver resolver = resolver("11140,서울특별시,중구,서울특별시 중구");

        assertTrue(resolver.resolve("", "11140").isEmpty());
        assertTrue(resolver.resolve("1", "11140").isEmpty());
        assertTrue(resolver.resolve("111", "11140").isEmpty());
    }

    @ParameterizedTest
    @CsvSource({
            "1, 11140",
            "11140, 11140",
            "ab, 11140",
            "11, 1114",
            "11, 111400",
            "11, 11A40",
            "26, 11140"
    })
    void 형식이_잘못되거나_서로_불일치하는_지역코드_pair는_해석하지_않는다(
            String provinceCode,
            String cityCountyDistrictCode
    ) {
        assertTrue(resolver("11140,서울특별시,중구,서울특별시 중구")
                .resolve(provinceCode, cityCountyDistrictCode)
                .isEmpty());
    }

    @Test
    void 헤더가_정확하지_않으면_초기화에_실패한다() {
        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> resolverWithContents(
                        "code,sido,sigungu,name\n11140,서울특별시,중구,서울특별시 중구"
                )
        );

        assertTrue(exception.getMessage().contains("header"));
    }

    @Test
    void 지역코드가_다섯자리_숫자가_아니면_해당_줄을_알리며_초기화에_실패한다() {
        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> resolver("1114,서울특별시,중구,서울특별시 중구")
        );

        assertTrue(exception.getMessage().contains("line 2"));
        assertTrue(exception.getMessage().contains("regionCode"));
    }

    @Test
    void 중복된_지역코드가_있으면_해당_코드를_알리며_초기화에_실패한다() {
        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> resolver(
                        "11140,서울특별시,중구,서울특별시 중구",
                        "11140,서울특별시,다른구,서울특별시 다른구"
                )
        );

        assertTrue(exception.getMessage().contains("duplicate"));
        assertTrue(exception.getMessage().contains("11140"));
    }

    @Test
    void 필수_셀이_비어있으면_열과_줄을_알리며_초기화에_실패한다() {
        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> resolver("11140,서울특별시,,서울특별시 중구")
        );

        assertTrue(exception.getMessage().contains("line 2"));
        assertTrue(exception.getMessage().contains("sigungu"));
    }

    @Test
    void 데이터_열이_네개가_아니면_해당_줄을_알리며_초기화에_실패한다() {
        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> resolver("11140,서울특별시,중구")
        );

        assertTrue(exception.getMessage().contains("line 2"));
        assertTrue(exception.getMessage().contains("4 columns"));
    }

    @Test
    void 직전_행정구역코드는_현재_지역명으로_해석한다() {
        CsvRegionCodeResolver resolver = resolverWithContentsAndAliases(
                HEADER + "\n12210,전남광주통합특별시,동구,전남광주통합특별시 동구",
                ALIAS_HEADER + "\n29110,12210"
        );

        assertEquals("전남광주통합특별시 동구", resolver.resolve("29", "29110").orElseThrow());
        assertEquals("전남광주통합특별시 동구", resolver.resolve("12", "12210").orElseThrow());
    }

    @Test
    void 현재_지역코드는_자신과_모든_과거_코드를_반환한다() {
        CsvRegionCodeResolver resolver = resolverWithContentsAndAliases(
                HEADER + "\n12210,전남광주통합특별시,동구,전남광주통합특별시 동구",
                ALIAS_HEADER + "\n29110,12210"
        );

        assertEquals(Set.of("12210", "29110"), resolver.equivalentCodes("12210").orElseThrow());
    }

    @Test
    void 과거_지역코드도_동일한_현재_지역_코드_집합을_반환한다() {
        CsvRegionCodeResolver resolver = resolverWithContentsAndAliases(
                HEADER + "\n12210,전남광주통합특별시,동구,전남광주통합특별시 동구",
                ALIAS_HEADER + "\n29110,12210"
        );

        assertEquals(Set.of("12210", "29110"), resolver.equivalentCodes("29110").orElseThrow());
    }

    @Test
    void 동등_지역코드_집합은_불변이다() {
        CsvRegionCodeResolver resolver = resolverWithContentsAndAliases(
                HEADER + "\n12210,전남광주통합특별시,동구,전남광주통합특별시 동구",
                ALIAS_HEADER + "\n29110,12210"
        );

        Set<String> equivalentCodes = resolver.equivalentCodes("12210").orElseThrow();

        assertThrows(UnsupportedOperationException.class, () -> equivalentCodes.add("99999"));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "1", "1111", "111111", "12A10"})
    void 형식이_잘못된_시군구코드는_동등코드로_해석하지_않는다(String regionCode) {
        CsvRegionCodeResolver resolver = resolver("11140,서울특별시,중구,서울특별시 중구");

        assertTrue(resolver.equivalentCodes(regionCode).isEmpty());
    }

    @Test
    void 정본_지역에_존재하는_시도_prefix만_등록된_시도코드다() {
        CsvRegionCodeResolver resolver = resolver("11140,서울특별시,중구,서울특별시 중구");

        assertTrue(resolver.isRegisteredProvinceCode("11"));
        assertFalse(resolver.isRegisteredProvinceCode("99"));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "1", "111", "1A"})
    void 형식이_잘못된_시도코드는_등록되지_않는다(String provinceCode) {
        CsvRegionCodeResolver resolver = resolver("11140,서울특별시,중구,서울특별시 중구");

        assertFalse(resolver.isRegisteredProvinceCode(provinceCode));
    }

    @Test
    void 시도_전체_필터는_소속_정본과_과거_시군구코드를_모두_반환한다() {
        CsvRegionCodeResolver resolver = resolverWithContentsAndAliases(
                HEADER + "\n12210,전남광주통합특별시,동구,전남광주통합특별시 동구"
                        + "\n12240,전남광주통합특별시,서구,전남광주통합특별시 서구",
                ALIAS_HEADER + "\n29110,12210\n29140,12240\n46110,12210\n46140,12240"
        );

        assertEquals(
                Set.of("12210", "12240", "29110", "29140", "46110", "46140"),
                resolver.filterCodes("12").orElseThrow()
        );
    }

    @Test
    void 하위_구가_있는_시_필터는_자신과_소속_구의_정본과_과거코드를_반환한다() {
        CsvRegionCodeResolver resolver = resolverWithContentsAndAliases(
                HEADER + "\n41110,경기도,수원시,경기도 수원시"
                        + "\n41111,경기도,수원시 장안구,경기도 수원시 장안구"
                        + "\n41113,경기도,수원시 권선구,경기도 수원시 권선구"
                        + "\n41130,경기도,성남시,경기도 성남시",
                ALIAS_HEADER + "\n41112,41111"
        );

        assertEquals(
                Set.of("41110", "41111", "41112", "41113"),
                resolver.filterCodes("41110").orElseThrow()
        );
    }

    @Test
    void 코드_접두사가_같아도_이름이_다른_시군구는_하위_지역으로_포함하지_않는다() {
        CsvRegionCodeResolver resolver = resolver(
                "43740,충청북도,영동군,충청북도 영동군",
                "43745,충청북도,증평군,충청북도 증평군"
        );

        assertEquals(Set.of("43740"), resolver.filterCodes("43740").orElseThrow());
    }

    @Test
    void 미등록_지역코드는_해석하지_않는다() {
        CsvRegionCodeResolver resolver = resolverWithContentsAndAliases(
                HEADER + "\n12210,전남광주통합특별시,동구,전남광주통합특별시 동구",
                ALIAS_HEADER + "\n29110,12210"
        );

        assertTrue(resolver.equivalentCodes("99999").isEmpty());
    }

    @Test
    void 별칭의_현재_지역코드가_정본에_없으면_초기화에_실패한다() {
        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> resolverWithContentsAndAliases(
                        HEADER + "\n12210,전남광주통합특별시,동구,전남광주통합특별시 동구",
                        ALIAS_HEADER + "\n29110,12999"
                )
        );

        assertTrue(exception.getMessage().contains("12999"));
        assertTrue(exception.getMessage().contains("currentRegionCode"));
    }

    @Test
    void 중복된_직전_지역코드가_있으면_초기화에_실패한다() {
        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> resolverWithContentsAndAliases(
                        HEADER + "\n12210,전남광주통합특별시,동구,전남광주통합특별시 동구",
                        ALIAS_HEADER + "\n29110,12210\n29110,12210"
                )
        );

        assertTrue(exception.getMessage().contains("duplicate"));
        assertTrue(exception.getMessage().contains("29110"));
    }

    @Test
    void 별칭_지역코드가_다섯자리_숫자가_아니면_초기화에_실패한다() {
        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> resolverWithContentsAndAliases(
                        HEADER + "\n12210,전남광주통합특별시,동구,전남광주통합특별시 동구",
                        ALIAS_HEADER + "\n2911,12210"
                )
        );

        assertTrue(exception.getMessage().contains("legacyRegionCode"));
        assertTrue(exception.getMessage().contains("five digits"));
    }

    @Test
    void 별칭의_직전_지역코드가_현재_정본과_충돌하면_초기화에_실패한다() {
        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> resolverWithContentsAndAliases(
                        HEADER + "\n12210,전남광주통합특별시,동구,전남광주통합특별시 동구",
                        ALIAS_HEADER + "\n12210,12210"
                )
        );

        assertTrue(exception.getMessage().contains("12210"));
        assertTrue(exception.getMessage().contains("canonical"));
    }

    @Test
    void 공식_리소스는_출처와_시행일_및_직전_지역코드_별칭을_포함한다() throws IOException {
        Resource resource = new ClassPathResource("region/regions.csv");
        Resource aliasResource = new ClassPathResource("region/region-code-aliases.csv");
        List<String> lines = readLines(resource);
        List<String> aliasLines = readLines(aliasResource);
        List<String> regionRows = dataRows(lines);
        List<String> aliasRows = dataRows(aliasLines);

        assertEquals(HEADER, lines.getFirst());
        assertEquals(ALIAS_HEADER, aliasLines.getFirst());
        assertTrue(lines.contains(SOURCE_METADATA));
        assertTrue(lines.contains(EFFECTIVE_DATE_METADATA));
        assertTrue(aliasLines.contains(SOURCE_METADATA));
        assertTrue(aliasLines.contains(EFFECTIVE_DATE_METADATA));
        assertEquals(269, regionRows.size());
        assertEquals(269, uniqueFirstColumn(regionRows).size());
        assertEquals(27, aliasRows.size());
        assertEquals(27, uniqueFirstColumn(aliasRows).size());
        assertTrue(regionRows.contains("11140,서울특별시,중구,서울특별시 중구"));
        assertTrue(regionRows.contains("36110,세종특별자치시,세종특별자치시,세종특별자치시"));
        assertTrue(aliasRows.contains("29110,12210"));
        assertTrue(aliasRows.contains("46110,12110"));

        CsvRegionCodeResolver resolver = new CsvRegionCodeResolver(resource, aliasResource);
        assertEquals("서울특별시 중구", resolver.resolve("11", "11140").orElseThrow());
        assertEquals("세종특별자치시", resolver.resolve("36", "36110").orElseThrow());
        assertEquals("전남광주통합특별시 동구", resolver.resolve("29", "29110").orElseThrow());
        assertEquals("전남광주통합특별시 목포시", resolver.resolve("46", "46110").orElseThrow());
    }

    @Test
    void 법정동_코드의_읍면동_이름과_주소_앞부분의_가장_좁은_지역을_읽는다() {
        CsvRegionCodeResolver resolver = new CsvRegionCodeResolver(new ClassPathResource("region/regions.csv"),
                new ClassPathResource("region/region-code-aliases.csv"));

        assertEquals("공덕동", resolver.neighborhoodName("1144010200").orElseThrow());
        assertEquals("도양읍", resolver.neighborhoodName(
                resolver.findByAddress("전남광주통합특별시 고흥군 도양읍 용정리").orElseThrow().regionCode()
                        .substring(0, 8) + "21").orElseThrow());
        assertTrue(resolver.neighborhoodName("9999999999").isEmpty());
        assertTrue(resolver.neighborhoodName(null).isEmpty());

        assertEquals("경기도 과천시 주암동", regionOf(resolver, "경기도 과천시 주암동"));
        assertEquals("충청북도 제천시", regionOf(resolver, "충청북도 제천시 의병대로10길 10(서부동)"));
        assertEquals("경기도 수원시 장안구", regionOf(resolver, "경기도  수원시 장안구 서부로 2066"));
        assertEquals("세종특별자치시", regionOf(resolver, "세종특별자치시 한누리대로 1"));
        assertTrue(resolver.findByAddress("과천주암지구 C2블록").isEmpty());
        assertTrue(resolver.findByAddress(null).isEmpty());
    }

    @Test
    void 공고문이_합치기_전_시도_이름이나_줄인_이름으로_적은_주소도_지금_지역으로_읽는다() {
        CsvRegionCodeResolver resolver = new CsvRegionCodeResolver(new ClassPathResource("region/regions.csv"),
                new ClassPathResource("region/region-code-aliases.csv"));

        assertEquals("전남광주통합특별시 북구", regionOf(resolver, "광주광역시 북구 첨단과기로 1"));
        assertEquals("전남광주통합특별시 목포시", regionOf(resolver, "전라남도 목포시 영산로 1"));
        assertEquals("전북특별자치도 익산시", regionOf(resolver, "전라북도 익산시 무왕로 1"));
        assertEquals("서울특별시 마포구 공덕동", regionOf(resolver, "서울 마포구 공덕동 1"));
        assertEquals("경기도 광주시", regionOf(resolver, "경기 광주시 경안로 1"));
        assertTrue(resolver.findByAddress("세종대로 110").isEmpty());
        assertTrue(resolver.findByAddress("광주시 경안로 1").isEmpty());
    }

    @Test
    void 한_시도에만_있는_시군구부터_적은_주소에만_시도를_붙인다() {
        CsvRegionCodeResolver resolver = new CsvRegionCodeResolver(new ClassPathResource("region/regions.csv"),
                new ClassPathResource("region/region-code-aliases.csv"));

        assertEquals("전북특별자치도 남원시 노송로 1255-9", resolver.withProvince("남원시 노송로 1255-9"));
        assertEquals("경기도 수원시 영통구 창룡대로 250", resolver.withProvince(" 수원시 영통구 창룡대로 250"));
        // 구 없이 적은 광주시는 경기도 광주시이고, 광주광역시를 줄여 적은 광주시는 구를 적는다.
        assertEquals("경기도 광주시 광주역8로 14", resolver.withProvince("광주시 광주역8로 14"));
        // 여러 시도에 있는 이름, 시도부터 적은 주소, 시·군·구로 시작하지 않는 주소는 그대로 둔다.
        for (String address : List.of("중구 다산로 32", "강서구 마곡동 1", "고성군 고성읍 1", "광주시 광산구 신촌동 709-17",
                "광주시 북구", "광주시", "광주 북구 첨단과기로 1", "광주광역시 북구 첨단과기로 1",
                "서울 강남구 도곡로 242", "경상북도 경산시 봉황길 31", "부곡시장1길 38")) {
            assertEquals(address, resolver.withProvince(address));
        }
        assertNull(resolver.withProvince(null));
    }

    private static String regionOf(CsvRegionCodeResolver resolver, String address) {
        return resolver.findByAddress(address).orElseThrow().displayName();
    }

    private static CsvRegionCodeResolver resolver(String... rows) {
        String contents = HEADER + "\n" + String.join("\n", rows);
        return resolverWithContents(contents);
    }

    private static CsvRegionCodeResolver resolverWithContents(String contents) {
        return resolverWithContentsAndAliases(contents, ALIAS_HEADER);
    }

    private static CsvRegionCodeResolver resolverWithContentsAndAliases(String contents, String aliasContents) {
        Resource resource = new ByteArrayResource(contents.getBytes(StandardCharsets.UTF_8));
        Resource aliasResource = new ByteArrayResource(aliasContents.getBytes(StandardCharsets.UTF_8));
        return new CsvRegionCodeResolver(resource, aliasResource,
                new ByteArrayResource((HEADER + "\n").getBytes(StandardCharsets.UTF_8)));
    }

    private static List<String> readLines(Resource resource) throws IOException {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8))) {
            return reader.lines().toList();
        }
    }

    private static List<String> dataRows(List<String> lines) {
        return lines.stream()
                .skip(1)
                .filter(line -> !line.startsWith("#"))
                .toList();
    }

    private static Set<String> uniqueFirstColumn(List<String> lines) {
        Set<String> regionCodes = new HashSet<>();
        lines.stream()
                .map(line -> line.split(",", -1)[0])
                .forEach(regionCodes::add);
        return regionCodes;
    }
}
