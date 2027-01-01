package com.toadzip.backend.ingest.kapt.domain;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.toList;

import com.toadzip.backend.location.domain.DistrictNames;
import com.toadzip.backend.location.domain.RoadNumberAddress;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/**
 * 두꺼비집 단지를 K-apt 단지에 잇는다. 두꺼비집은 한 주소의 영구임대와 국민임대를 따로 두지만 K-apt는 한 단지로 두므로, 주소가 같은 단지를
 * 묶어 세대수의 합으로 견준다. 어느 단계든 한 곳으로 정해질 때만 잇는다.
 * <ol>
 *     <li>도로명주소가 같은 K-apt 단지가 한 곳이면 잇는다. 세대수 합이 K-apt보다 많으면 다른 단지로 본다. 일부 동만 임대인 단지가 있어 적은
 *     것은 괜찮다.</li>
 *     <li>여러 곳이면 세대수가 같은 곳을 고른다.</li>
 *     <li>주소가 다르면 세대수가 같고 길이나 단지 이름도 같은 곳에 잇는다. 출입구마다 건물번호가 달라 서로 다른 번호를 적은 단지가 있다.
 *     긴 길은 여러 읍·면을 지나므로 읍·면이 다르면 잇지 않는다. 같은 곳을 고른 두꺼비집 단지가 여럿이면 어느 쪽인지 모르므로 잇지 않는다.</li>
 * </ol>
 */
public final class KaptComplexLinker {

    private static final int SAME_COUNT_GAP = 3;
    private static final double SIMILAR_COUNT_RATIO = 0.03;
    /** 이보다 작은 단지는 우연히 세대수가 같은 곳이 많아 주소 없이 잇지 않는다. */
    private static final int LEAST_COUNT_WITHOUT_ADDRESS = 100;

    private final List<Candidate> candidates;
    private final Map<RoadNumberAddress, List<Candidate>> byAddress = new HashMap<>();

    private KaptComplexLinker(List<Candidate> candidates) {
        this.candidates = candidates;
        candidates.forEach(candidate -> candidate.places().forEach(place -> byAddress
                .computeIfAbsent(place, ignored -> new ArrayList<>()).add(candidate)));
    }

    /** @return 이어진 단지 ID마다 K-apt 단지 코드 */
    public static Map<Long, String> link(List<Complex> complexes, List<KaptComplex> kaptComplexes) {
        KaptComplexLinker linker = new KaptComplexLinker(kaptComplexes.stream().filter(KaptComplex::isDescribed)
                .map(Candidate::of).toList());
        return linker.link(complexes);
    }

    private Map<Long, String> link(List<Complex> complexes) {
        List<Site> sites = sites(complexes);
        Map<Long, String> links = new HashMap<>();
        Set<String> linked = new HashSet<>();
        List<Site> left = new ArrayList<>();
        for (Site site : sites) {
            Optional<Candidate> found = sameAddress(site);
            found.ifPresentOrElse(candidate -> {
                site.linkTo(candidate, links);
                linked.add(candidate.kaptCode());
            }, () -> left.add(site));
        }
        Map<Candidate, List<Site>> chosen = new LinkedHashMap<>();
        for (Site site : left) {
            withoutAddress(site, linked).ifPresent(candidate -> chosen
                    .computeIfAbsent(candidate, ignored -> new ArrayList<>()).add(site));
        }
        chosen.forEach((candidate, choosers) -> {
            if (choosers.size() == 1) {
                choosers.getFirst().linkTo(candidate, links);
            }
        });
        return links;
    }

    private static List<Site> sites(List<Complex> complexes) {
        Map<List<Object>, List<Complex>> grouped = complexes.stream()
                .filter(complex -> complex.place().isPresent())
                .collect(groupingBy(complex -> List.of(complex.districtCode(), complex.place().get()),
                        LinkedHashMap::new, toList()));
        return grouped.values().stream().map(Site::new).toList();
    }

    private Optional<Candidate> sameAddress(Site site) {
        List<Candidate> found = byAddress.getOrDefault(site.place(), List.of()).stream()
                .filter(site::inSameCity).toList();
        if (found.size() == 1) {
            return found.stream().filter(candidate -> site.householdCount()
                    <= candidate.householdCount() + candidate.similarGap()).findFirst();
        }
        return sole(found, candidate -> candidate.gap(site) <= SAME_COUNT_GAP)
                .or(() -> sole(found, candidate -> candidate.gap(site) <= SAME_COUNT_GAP && candidate.sameName(site)))
                .or(() -> sole(found, candidate -> candidate.gap(site) <= candidate.similarGap()));
    }

    private Optional<Candidate> withoutAddress(Site site, Set<String> linked) {
        if (site.householdCount() < LEAST_COUNT_WITHOUT_ADDRESS) {
            return Optional.empty();
        }
        return sole(candidates, candidate -> candidate.gap(site) <= SAME_COUNT_GAP
                && !linked.contains(candidate.kaptCode())
                && (candidate.sameRoad(site) || candidate.sameName(site)) && site.inSameCity(candidate)
                && !site.inOtherTown(candidate));
    }

    private static Optional<Candidate> sole(List<Candidate> candidates, Predicate<Candidate> condition) {
        List<Candidate> found = candidates.stream().filter(condition).limit(2).toList();
        return found.stream().findFirst().filter(ignored -> found.size() == 1);
    }

    /** 두꺼비집 단지. 세대수를 모르면 null이다. */
    public record Complex(long id, String name, String districtCode, String roadAddress, Integer householdCount) {

        private Optional<RoadNumberAddress> place() {
            return RoadNumberAddress.parse(roadAddress);
        }
    }

    /** 주소가 같은 두꺼비집 단지들. */
    private record Site(List<Complex> complexes) {

        private RoadNumberAddress place() {
            return complexes.getFirst().place().orElseThrow();
        }

        private int householdCount() {
            return complexes.stream().map(Complex::householdCount).filter(Objects::nonNull)
                    .mapToInt(Integer::intValue).sum();
        }

        private boolean inSameCity(Candidate candidate) {
            String address = complexes.getFirst().roadAddress();
            return RoadNumberAddress.province(address).equals(RoadNumberAddress.province(candidate.address()))
                    && !DistrictNames.differInCity(address, candidate.address());
        }

        private boolean inOtherTown(Candidate candidate) {
            return DistrictNames.differInTown(complexes.getFirst().roadAddress(), candidate.address());
        }

        private void linkTo(Candidate candidate, Map<Long, String> links) {
            complexes.forEach(complex -> links.put(complex.id(), candidate.kaptCode()));
        }
    }

    private record Candidate(String kaptCode, String nameKey, String address, List<RoadNumberAddress> places,
            int householdCount) {

        private static Candidate of(KaptComplex complex) {
            String address = complex.getRoadAddress().replaceAll("\\([^)]*\\)", " ");
            List<RoadNumberAddress> places = Arrays.stream(address.split(","))
                    .flatMap(part -> RoadNumberAddress.parse(part).stream()).distinct().toList();
            return new Candidate(complex.getKaptCode(), KaptComplexLinker.nameKey(complex.getName()), address, places,
                    complex.getHouseholdCount());
        }

        private int gap(Site site) {
            return Math.abs(householdCount - site.householdCount());
        }

        /** 부대시설을 세대로 센 단지가 있어 조금 다른 것은 같은 단지로 본다. */
        private int similarGap() {
            return Math.max(SAME_COUNT_GAP, (int) (householdCount * SIMILAR_COUNT_RATIO));
        }

        private boolean sameRoad(Site site) {
            return places.stream().anyMatch(place -> place.road().equals(site.place().road()));
        }

        private boolean sameName(Site site) {
            return !nameKey.isEmpty() && site.complexes().stream()
                    .anyMatch(complex -> nameKey.equals(KaptComplexLinker.nameKey(complex.name())));
        }
    }

    /** 단지 이름에서 표기가 갈리는 브랜드와 유형을 뺀 나머지. */
    private static String nameKey(String name) {
        return name.replaceAll("\\([^)]*\\)", "")
                .replaceAll("아파트|임대|휴먼시아|천년나무|주공|행복주택|국민|영구|LH", "").replaceAll("[^가-힣A-Za-z0-9]", "");
    }
}
