package com.toadzip.backend.ingest.kapt.repository;

import static java.util.stream.Collectors.toMap;

import com.toadzip.backend.ingest.kapt.domain.KaptBasicInfo;
import com.toadzip.backend.ingest.kapt.domain.KaptComplex;
import com.toadzip.backend.ingest.kapt.domain.KaptFeeAmounts;
import com.toadzip.backend.ingest.kapt.domain.KaptFeeItem;
import com.toadzip.backend.ingest.kapt.domain.KaptInitialComplex;
import com.toadzip.backend.ingest.kapt.domain.KaptListing;
import com.toadzip.backend.ingest.kapt.domain.KaptMaintenanceFee;
import com.toadzip.backend.writeownership.service.WriteOwnershipGuard;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** K-apt 원천의 저장과 읽기. 단지 하나마다 따로 저장해, 중간에 멈춰도 받은 단지는 남는다. */
@Repository
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class KaptStore {

    private static final TypeReference<Map<KaptFeeItem, Map<String, Long>>> ITEMS = new TypeReference<>() {
    };

    private final KaptComplexRepository complexes;
    private final KaptMaintenanceFeeRepository fees;
    private final ObjectMapper mapper;
    private final WriteOwnershipGuard ownership;
    private final Clock clock;

    public Optional<Instant> findLastListedAt() {
        return complexes.findLastListedAt();
    }

    public List<KaptComplex> findAllComplexes() {
        return complexes.findAll();
    }

    public List<KaptMaintenanceFee> findAllFeesOf(YearMonth month) {
        return fees.findAllByFeeMonth(month.atDay(1));
    }

    public Optional<KaptComplex> findComplex(String kaptCode) {
        return complexes.findByKaptCode(kaptCode);
    }

    public List<KaptComplex> findComplexesOf(String legalDongCode) {
        return complexes.findAllByLegalDongCodeOrderByNameAscKaptCodeAsc(legalDongCode);
    }

    /** 단지 한 곳에서 금액이 올라온 관리비. 최근 달이 앞에 온다. */
    public Map<YearMonth, KaptFeeAmounts> findPublishedFeesSince(String kaptCode, YearMonth month) {
        Map<YearMonth, KaptFeeAmounts> published = new LinkedHashMap<>();
        fees.findAllByKaptCodeAndPublishedTrueAndFeeMonthGreaterThanEqualOrderByFeeMonthDesc(kaptCode, month.atDay(1))
                .forEach(fee -> published.put(fee.month(), amountsOf(fee)));
        return published;
    }

    /** K-apt 단지 코드마다 금액이 올라온 관리비. 최근 달이 앞에 온다. */
    public Map<String, Map<YearMonth, KaptFeeAmounts>> findPublishedFeesSince(YearMonth month) {
        Map<String, Map<YearMonth, KaptFeeAmounts>> published = new LinkedHashMap<>();
        fees.findAllByPublishedTrueAndFeeMonthGreaterThanEqualOrderByFeeMonthDesc(month.atDay(1)).forEach(
                fee -> published.computeIfAbsent(fee.getKaptCode(), ignored -> new LinkedHashMap<>())
                        .put(fee.month(), amountsOf(fee)));
        return published;
    }

    private KaptFeeAmounts amountsOf(KaptMaintenanceFee fee) {
        return new KaptFeeAmounts(mapper.readValue(fee.getItems(), ITEMS));
    }

    @Transactional
    public void saveListings(Collection<KaptListing> listings) {
        ownership.verifyWrite();
        Instant now = clock.instant();
        Map<String, KaptComplex> stored = complexes.findAll().stream()
                .collect(toMap(KaptComplex::getKaptCode, Function.identity()));
        for (KaptListing listing : listings) {
            KaptComplex complex = stored.get(listing.kaptCode());
            if (complex == null) {
                complexes.save(KaptComplex.listed(listing, now));
                continue;
            }
            complex.relist(listing, now);
        }
    }

    @Transactional
    public void saveInfo(String kaptCode, KaptBasicInfo info) {
        ownership.verifyWrite();
        complexes.findByKaptCode(kaptCode).orElseThrow().describe(info, clock.instant());
    }

    /** 기본정보를 받은 적 없는 단지만 채운다. @return 채운 단지 수 */
    @Transactional
    public int fillMissingInfos(Collection<KaptInitialComplex> initial) {
        ownership.verifyWrite();
        Instant now = clock.instant();
        Map<String, KaptInitialComplex> byCode = initial.stream()
                .collect(toMap(KaptInitialComplex::kaptCode, Function.identity()));
        List<KaptComplex> blank = complexes.findAll().stream()
                .filter(complex -> complex.getInfoCollectedAt() == null && byCode.containsKey(complex.getKaptCode()))
                .toList();
        blank.forEach(complex -> complex.describe(byCode.get(complex.getKaptCode()).info(), now));
        return blank.size();
    }

    /** 저장된 금액이 없는 달만 채운다. @return 채운 관리비 수 */
    @Transactional
    public int fillMissingFees(Collection<KaptInitialComplex> initial) {
        ownership.verifyWrite();
        List<YearMonth> months = initial.stream().flatMap(complex -> complex.commonTotals().keySet().stream())
                .distinct().toList();
        return months.stream().mapToInt(month -> fillMissingFees(month, initial)).sum();
    }

    private int fillMissingFees(YearMonth month, Collection<KaptInitialComplex> initial) {
        Map<String, KaptMaintenanceFee> stored = feesByCode(month);
        List<KaptInitialComplex> missing = initial.stream()
                .filter(complex -> complex.commonTotals().containsKey(month))
                .filter(complex -> Optional.ofNullable(stored.get(complex.kaptCode()))
                        .filter(KaptMaintenanceFee::isPublished).isEmpty())
                .toList();
        missing.forEach(complex -> collected(
                stored.getOrDefault(complex.kaptCode(), KaptMaintenanceFee.of(complex.kaptCode(), month)),
                KaptFeeAmounts.ofTotal(complex.commonTotals().get(month))));
        return missing.size();
    }

    private Map<String, KaptMaintenanceFee> feesByCode(YearMonth month) {
        return findAllFeesOf(month).stream().collect(toMap(KaptMaintenanceFee::getKaptCode, Function.identity()));
    }

    @Transactional
    public void saveFee(String kaptCode, YearMonth month, KaptFeeAmounts amounts) {
        ownership.verifyWrite();
        KaptMaintenanceFee fee = fees.findByKaptCodeAndFeeMonth(kaptCode, month.atDay(1))
                .orElseGet(() -> KaptMaintenanceFee.of(kaptCode, month));
        collected(fee, amounts);
        complexes.findByKaptCode(kaptCode).orElseThrow().recovered();
    }

    private void collected(KaptMaintenanceFee fee, KaptFeeAmounts amounts) {
        fee.collected(mapper.writeValueAsString(amounts.items()), amounts.isPublished(), clock.instant());
        fees.save(fee);
    }

    @Transactional
    public void markFailed(String kaptCode) {
        ownership.verifyWrite();
        complexes.findByKaptCode(kaptCode).orElseThrow().failed(clock.instant());
    }
}
