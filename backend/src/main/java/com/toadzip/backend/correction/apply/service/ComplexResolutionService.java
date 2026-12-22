package com.toadzip.backend.correction.apply.service;

import com.toadzip.backend.correction.apply.domain.PdfComplexes;
import com.toadzip.backend.correction.apply.dto.SupplyCorrection.ComplexResolutionRequest;
import com.toadzip.backend.correction.apply.dto.SupplyCorrection.ComplexResolutions;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;

/**
 * 관리자 화면의 단지 찾기. 지번 주소의 필지를 찾는 주소 검색은 외부 호출이라 DB 트랜잭션을 열기 전에 하고, 단지를 읽어 정하는 일만
 * 트랜잭션 안에서 한다({@link SupplyCorrectionService#resolveComplexes}). 그래서 이 클래스는 트랜잭션을 열지 않는다.
 */
@Service
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class ComplexResolutionService {
    private final PdfComplexLinking complexLinking;
    private final SupplyCorrectionService corrections;

    public ComplexResolutions resolve(long id, ComplexResolutionRequest request) {
        var overviews = request.overviews().stream().map(overview -> new PdfComplexes.Overview(overview.name(),
                overview.address(), overview.totalHouseholdCount())).toList();
        PdfComplexes pdf = PdfComplexes.read(overviews, request.sheetComplexNames());
        List<String> addresses = pdf.complexes().stream().flatMap(complex -> complex.address().stream()).toList();
        LotParcels parcels = complexLinking.lookUpParcels(id, addresses);
        return corrections.resolveComplexes(id, request.rentalType(), pdf, parcels);
    }
}
