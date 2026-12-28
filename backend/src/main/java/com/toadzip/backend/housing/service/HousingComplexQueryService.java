package com.toadzip.backend.housing.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.toadzip.backend.housing.dto.request.HousingComplexSearchRequest;
import com.toadzip.backend.housing.dto.response.HousingComplexDetailResponse;
import com.toadzip.backend.housing.dto.response.HousingComplexListResponse;
import com.toadzip.backend.housing.exception.HousingComplexNotFoundException;
import com.toadzip.backend.housing.query.domain.ComplexSort;
import com.toadzip.backend.housing.query.domain.MapBounds;
import com.toadzip.backend.housing.maintenance.service.MaintenanceFeeReader;
import com.toadzip.backend.housing.repository.ComplexDetailQueryRepository;
import com.toadzip.backend.housing.repository.ComplexDetailRow;
import com.toadzip.backend.housing.repository.CurrentAnnouncementRow;
import com.toadzip.backend.housing.repository.ComplexSummaryCursor;
import com.toadzip.backend.housing.repository.ComplexSummaryQueryRepository;
import com.toadzip.backend.housing.repository.ComplexSummaryRow;
import com.toadzip.backend.housing.repository.HousingComplexFilterCondition;
import com.toadzip.backend.housing.repository.HousingComplexSearchCondition;

@Service
public class HousingComplexQueryService {

    private static final ZoneId SEOUL_ZONE = ZoneId.of("Asia/Seoul");

    private final ComplexSummaryQueryRepository repository;

    private final ComplexDetailQueryRepository detailRepository;

    private final HousingComplexSummaryMapper summaryMapper;

    private final HousingComplexDetailMapper detailMapper;

    private final ComplexCurrentSupplies currentSupplies;

    private final MaintenanceFeeReader maintenanceFees;

    private final HousingComplexCursorCodec cursorCodec;

    private final HousingComplexSearchRequestNormalizer requestNormalizer;

    private final Clock clock;

    @Autowired
    public HousingComplexQueryService(
            ComplexSummaryQueryRepository repository,
            HousingComplexSummaryMapper summaryMapper,
            ComplexDetailQueryRepository detailRepository,
            HousingComplexDetailMapper detailMapper,
            ComplexCurrentSupplies currentSupplies,
            MaintenanceFeeReader maintenanceFees,
            HousingComplexSearchRequestNormalizer requestNormalizer,
            Clock clock
    ) {
        this.repository = repository;
        this.summaryMapper = summaryMapper;
        this.detailRepository = detailRepository;
        this.detailMapper = detailMapper;
        this.currentSupplies = currentSupplies;
        this.maintenanceFees = maintenanceFees;
        this.cursorCodec = new HousingComplexCursorCodec();
        this.requestNormalizer = requestNormalizer;
        this.clock = clock;
    }

    HousingComplexQueryService(
            ComplexSummaryQueryRepository repository,
            HousingComplexSummaryMapper summaryMapper,
            HousingComplexSearchRequestNormalizer requestNormalizer,
            Clock clock
    ) {
        this(repository, summaryMapper, null, null, null, null, requestNormalizer, clock);
    }

    @Transactional(readOnly = true)
    public HousingComplexListResponse getComplexes(
            HousingComplexSearchRequest request,
            ComplexSort sort,
            String cursor,
            int size
    ) {
        MapBounds bounds = requestNormalizer.normalizeListBounds(request);
        ComplexSort normalizedSort = normalizedSort(sort);
        HousingComplexFilterCondition filters = requestNormalizer.normalizeFilters(request);
        HousingComplexSearchCondition condition = new HousingComplexSearchCondition(bounds, filters);
        ComplexSummaryCursor decodedCursor = decodeCursor(cursor, normalizedSort);
        List<ComplexSummaryRow> fetched = repository.findPage(
                condition,
                normalizedSort,
                decodedCursor,
                size + 1
        );
        boolean hasNext = fetched.size() > size;
        List<ComplexSummaryRow> page = fetched.stream().limit(size).toList();
        return new HousingComplexListResponse(
                summaryMapper.toListItems(page, filters.today()),
                nextCursor(page, hasNext, normalizedSort),
                hasNext,
                repository.count(condition)
        );
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public HousingComplexDetailResponse getComplex(long complexId) {
        LocalDate today = today();
        ComplexDetailRow complex = detailRepository.findComplex(complexId)
                .orElseThrow(HousingComplexNotFoundException::new);
        long resolvedId = complex.complexId();
        List<CurrentAnnouncementRow> announcements = detailRepository.findCurrentAnnouncements(resolvedId, today);
        ComplexCurrentSupplies.Result supplies = currentSupplies.read(resolvedId, announcements);
        return detailMapper.toResponse(
                complex,
                detailRepository.findHousingTypes(resolvedId),
                supplies.conditions(),
                announcements,
                supplies.targets(),
                supplies.homes(),
                supplies.unconfirmedAnnouncementIds(),
                maintenanceFees.find(resolvedId),
                today
        );
    }

    private ComplexSort normalizedSort(ComplexSort sort) {
        if (sort == null) {
            return ComplexSort.RECRUITING_FIRST;
        }
        return sort;
    }

    private ComplexSummaryCursor decodeCursor(String cursor, ComplexSort sort) {
        if (cursor == null) {
            return null;
        }
        return cursorCodec.decode(cursor, sort);
    }

    private String nextCursor(List<ComplexSummaryRow> page, boolean hasNext, ComplexSort sort) {
        if (!hasNext) {
            return null;
        }
        ComplexSummaryRow finalItem = page.getLast();
        return cursorCodec.encode(cursorOf(finalItem, sort));
    }

    private ComplexSummaryCursor cursorOf(ComplexSummaryRow row, ComplexSort sort) {
        return switch (sort) {
            case RECRUITING_FIRST -> recruitingCursor(row);
            case LATEST_ANNOUNCEMENT -> dateCursor(sort, row.postedDate(), row.complexId());
            case DEPOSIT_ASC -> decimalCursor(sort, row.depositMin(), row.complexId());
            case MONTHLY_RENT_ASC -> decimalCursor(sort, row.monthlyRentMin(), row.complexId());
            case AREA_DESC -> decimalCursor(sort, row.exclusiveAreaMax(), row.complexId());
            case COMPLETION_DATE_DESC -> dateCursor(sort, row.completionDate(), row.complexId());
        };
    }

    private ComplexSummaryCursor recruitingCursor(ComplexSummaryRow row) {
        ComplexSummaryCursor.RecruitingDateValue primaryValue = null;
        if (row.postedDate() != null) {
            boolean recruiting = row.applicationStatus() != null && !row.applicationStatus().isFinished();
            primaryValue = new ComplexSummaryCursor.RecruitingDateValue(recruiting, row.postedDate());
        }
        return new ComplexSummaryCursor(ComplexSort.RECRUITING_FIRST, primaryValue, row.complexId());
    }

    private ComplexSummaryCursor dateCursor(ComplexSort sort, LocalDate value, long complexId) {
        ComplexSummaryCursor.DateValue primaryValue = null;
        if (value != null) {
            primaryValue = new ComplexSummaryCursor.DateValue(value);
        }
        return new ComplexSummaryCursor(sort, primaryValue, complexId);
    }

    private ComplexSummaryCursor decimalCursor(ComplexSort sort, BigDecimal value, long complexId) {
        ComplexSummaryCursor.DecimalValue primaryValue = null;
        if (value != null) {
            primaryValue = new ComplexSummaryCursor.DecimalValue(value);
        }
        return new ComplexSummaryCursor(sort, primaryValue, complexId);
    }

    private LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), SEOUL_ZONE);
    }
}
