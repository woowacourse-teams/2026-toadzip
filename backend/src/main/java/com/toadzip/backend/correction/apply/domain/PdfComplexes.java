package com.toadzip.backend.correction.apply.domain;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * 공고문 PDF가 말하는 단지들. 공급표 단지명마다 PDF 단지 하나를 두고, 단지 개요(이름·주소·세대수)와 짝짓는다.
 * 짝은 앞 규칙부터 정하고, 정해진 개요·단지명은 뒤 규칙에서 뺀다. 한 개요는 한 단지명과만 짝이다.
 * (1) 이름이 같다. (2) 공급표 단지명이 비었고 개요가 하나뿐이다. (3) 정규화한 이름이 한쪽이 다른 쪽을 포함하고, 그 단지명에 맞는 개요가
 * 하나이며 그 개요에 맞는 단지명도 하나다. 이름만으로 단지를 찾지 않고, 여기서는 PDF 안의 짝만 정한다.
 * 이름이 같아도 주소가 없는 개요는 공급표 단지명을 되풀이한 것일 수 있어(워커는 이름이 다른 공급표 단지와 개요를 따로 낸다)
 * 주소가 있는 개요를 먼저 찾고, 끝까지 짝이 없는 단지명에만 쓴다.
 * 이름이 빈 개요는 어느 단지인지 가리킬 수 없어 읽지 않는다(관리자 화면도 같은 개요를 버린다).
 */
public final class PdfComplexes {

    /** 공고문 단지 개요. 이름 말고는 공고문에 없으면 null이다. */
    public record Overview(String name, String address, Integer totalHouseholdCount, Integer parkingCount) {

        public Overview {
            name = name == null ? "" : name.strip();
            address = address == null || address.isBlank() ? null : address.strip();
        }

        /** 주차대수는 단지를 찾는 데 쓰지 않는다. 단지 찾기만 하면 이것으로 충분하다. */
        public Overview(String name, String address, Integer totalHouseholdCount) {
            this(name, address, totalHouseholdCount, null);
        }
    }

    /** 공급표 단지명(strip, 빈 문자열 포함)과 짝지은 개요. 짝이 없으면 overview는 비어 있다. */
    public record Complex(String sheetName, Optional<Overview> overview) {

        /** 공고 단지 이름 후보: 공급표 단지명, 비면 개요 이름. 둘 다 비면 빈 문자열이다. */
        public String announcedName() {
            if (!sheetName.isEmpty()) {
                return sheetName;
            }
            return overview.map(Overview::name).orElse("");
        }

        public Optional<String> address() {
            return overview.map(Overview::address);
        }
    }

    private final List<Complex> complexes;
    private final List<String> missingFromSheet;

    private PdfComplexes(List<Complex> complexes, List<String> missingFromSheet) {
        this.complexes = List.copyOf(complexes);
        this.missingFromSheet = List.copyOf(missingFromSheet);
    }

    public static PdfComplexes read(List<Overview> overviews, List<String> sheetNames) {
        List<String> names = sheetNames.stream().map(String::strip).distinct().toList();
        List<Overview> named = overviews.stream().filter(overview -> !overview.name().isEmpty()).toList();
        Map<String, Overview> paired = new LinkedHashMap<>();
        List<Overview> unpaired = new ArrayList<>(named);
        Map<String, Overview> echoes = setAsideEchoes(names, unpaired);
        pairBySameName(names, unpaired, paired);
        pairBlankNameWithOnlyOverview(names, named, unpaired, paired);
        pairByContainedName(names, unpaired, paired);
        echoes.forEach(paired::putIfAbsent);
        List<Complex> complexes = names.stream()
                .map(name -> new Complex(name, Optional.ofNullable(paired.get(name)))).toList();
        List<String> missing = unpaired.stream().filter(overview -> overview.address() != null)
                .map(Overview::name).toList();
        return new PdfComplexes(complexes, missing);
    }

    /** 공급표 단지명 순서대로 읽은 PDF 단지. */
    public List<Complex> complexes() {
        return complexes;
    }

    /** 주소가 있는 개요 가운데 어느 공급표 단지와도 짝이 없는 개요의 이름. 공급표에서 빠진 단지일 수 있다. */
    public List<String> missingFromSheet() {
        return missingFromSheet;
    }

    private static Map<String, Overview> setAsideEchoes(List<String> names, List<Overview> unpaired) {
        Map<String, Overview> echoes = new LinkedHashMap<>();
        for (String name : names) {
            unpaired.stream().filter(overview -> overview.address() == null && overview.name().equals(name)).findFirst()
                    .ifPresent(overview -> pair(name, overview, unpaired, echoes));
        }
        return echoes;
    }

    private static void pairBySameName(List<String> names, List<Overview> unpaired, Map<String, Overview> paired) {
        for (String name : names) {
            unpaired.stream().filter(overview -> overview.name().equals(name)).findFirst()
                    .ifPresent(overview -> pair(name, overview, unpaired, paired));
        }
    }

    private static void pairBlankNameWithOnlyOverview(List<String> names, List<Overview> overviews,
            List<Overview> unpaired, Map<String, Overview> paired) {
        if (names.contains("") && !paired.containsKey("") && overviews.size() == 1 && unpaired.size() == 1) {
            pair("", unpaired.getFirst(), unpaired, paired);
        }
    }

    private static void pairByContainedName(List<String> names, List<Overview> unpaired,
            Map<String, Overview> paired) {
        List<String> unpairedNames = names.stream().filter(name -> !paired.containsKey(name)).toList();
        Map<String, Overview> found = new LinkedHashMap<>();
        for (String name : unpairedNames) {
            List<Overview> matching = unpaired.stream().filter(overview -> related(name, overview.name())).toList();
            if (matching.size() == 1 && relatedNames(unpairedNames, matching.getFirst()).size() == 1) {
                found.put(name, matching.getFirst());
            }
        }
        found.forEach((name, overview) -> pair(name, overview, unpaired, paired));
    }

    private static List<String> relatedNames(List<String> names, Overview overview) {
        return names.stream().filter(name -> related(name, overview.name())).toList();
    }

    private static void pair(String name, Overview overview, List<Overview> unpaired, Map<String, Overview> paired) {
        paired.put(name, overview);
        unpaired.remove(overview);
    }

    private static boolean related(String sheetName, String overviewName) {
        String sheet = normalized(sheetName);
        String overview = normalized(overviewName);
        if (sheet.isEmpty() || overview.isEmpty()) {
            return false;
        }
        return sheet.contains(overview) || overview.contains(sheet);
    }

    /** NFKC, 소문자, 공백·문장부호·기호를 뺀 이름. */
    private static String normalized(String name) {
        return Normalizer.normalize(name, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)
                .replaceAll("[\\p{IsWhite_Space}\\p{P}\\p{S}]", "");
    }
}
