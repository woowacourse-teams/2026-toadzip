package com.toadzip.backend.announcement.complex.repository;

import com.toadzip.backend.region.domain.RegionCode;
import com.toadzip.backend.region.repository.RegionCodeResolver;
import com.toadzip.backend.region.repository.RegionSearchResult;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * 아직 제품 단지에 이어지지 않은 공고 단지의 지역. 새로 짓는 단지는 공고가 먼저 나와 이을 단지가 없으므로, 기관이나 공고문이 적은 주소로
 * 지역을 읽는다. 확정 전 공고는 기관 준비 단지를, 확정한 공고는 공고 단지를 본다({@link AnnouncementComplexLinkSql#LINKS}와 같은
 * 기준). 공고 목록·상세의 지역, 공고 목록의 지역 필터와 통합 검색이 함께 쓴다.
 */
@Repository
public class UnlinkedComplexRegions {

    /** 이어지지 않은 공고 단지의 주소. 공고({@code announcement_id})와 주소({@code road_address}) 한 쌍이 한 행이다. */
    public static final String ADDRESSES = """
            SELECT unlinked.announcement_id, unlinked.road_address FROM (
                SELECT agency.announcement_id, agency.road_address
                FROM agency_complexes agency
                JOIN announcements announcement ON announcement.id = agency.announcement_id
                WHERE agency.housing_complex_id IS NULL AND agency.present_in_source
                  AND announcement.supply_confirmed_at IS NULL
                UNION
                SELECT confirmed.announcement_id, confirmed.road_address
                FROM announcement_complexes confirmed
                JOIN announcements announcement ON announcement.id = confirmed.announcement_id
                WHERE NOT EXISTS (SELECT 1 FROM announcement_complex_links link
                      WHERE link.announcement_complex_id = confirmed.id)
                  AND announcement.supply_confirmed_at IS NOT NULL
                  AND EXISTS (SELECT 1 FROM supply_rows supply_row
                      WHERE supply_row.announcement_complex_id = confirmed.id AND supply_row.admin_excluded = false)
            ) unlinked
            WHERE unlinked.road_address IS NOT NULL
            """;

    private final JdbcClient jdbc;
    private final RegionCodeResolver regions;

    public UnlinkedComplexRegions(JdbcClient jdbc, RegionCodeResolver regions) {
        this.jdbc = jdbc;
        this.regions = regions;
    }

    /** 공고별 지역. 주소에서 지역을 읽지 못한 공고는 없다. */
    public Map<Long, List<RegionSearchResult>> findAll(Collection<Long> announcementIds) {
        if (announcementIds.isEmpty()) {
            return Map.of();
        }
        return group(jdbc.sql(ADDRESSES + " AND unlinked.announcement_id IN (:ids) ORDER BY 1, 2")
                .param("ids", announcementIds).query(Address.class).list());
    }

    /** 고른 지역에 이어지지 않은 단지가 있는 공고. */
    public Set<Long> announcementIdsIn(Set<RegionCode> codes) {
        return group(jdbc.sql(ADDRESSES).query(Address.class).list()).entrySet().stream()
                .filter(entry -> entry.getValue().stream().anyMatch(region -> contains(codes, region)))
                .map(Map.Entry::getKey).collect(Collectors.toUnmodifiableSet());
    }

    private Map<Long, List<RegionSearchResult>> group(List<Address> addresses) {
        return addresses.stream()
                .map(address -> regions.findByAddress(address.roadAddress())
                        .map(region -> Map.entry(address.announcementId(), region)))
                .flatMap(Optional::stream)
                .collect(Collectors.groupingBy(Map.Entry::getKey,
                        Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
    }

    private static boolean contains(Set<RegionCode> codes, RegionSearchResult region) {
        return codes.stream().anyMatch(code -> code.contains(region.regionCode(), region.districtCode()));
    }

    private record Address(long announcementId, String roadAddress) {
    }
}
