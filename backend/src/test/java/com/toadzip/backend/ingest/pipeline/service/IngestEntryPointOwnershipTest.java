package com.toadzip.backend.ingest.pipeline.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;

import com.toadzip.backend.ingest.floorplan.service.FloorPlanRefinementService;
import com.toadzip.backend.ingest.lh.floorplan.service.LhAnnouncementPageCollectionService;
import com.toadzip.backend.ingest.lh.result.service.LhRecruitmentResultCollectionService;
import com.toadzip.backend.ingest.collection.board.service.BoardAnnouncementCollection;
import com.toadzip.backend.ingest.kapt.service.KaptComplexCollectionService;
import com.toadzip.backend.ingest.kapt.service.KaptMaintenanceFeeCollectionService;
import com.toadzip.backend.ingest.kapt.service.MaintenanceFeeRefinementService;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.service.LhAnnouncementCatalogCollectionService;
import com.toadzip.backend.ingest.lh.collection.leasecatalog.service.LhLeaseCatalogCollectionService;
import com.toadzip.backend.ingest.lh.collection.service.LhAnnouncementExternalCollectionService;
import com.toadzip.backend.ingest.refinement.service.BoardAnnouncementRefinementService;
import com.toadzip.backend.ingest.lh.enrichment.service.LhHousingTypeHouseholdEnrichmentService;
import com.toadzip.backend.ingest.lh.refinement.service.LhAnnouncementRefinementService;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** 수집·정제 진입점마다 실행 소유권 없이 부르면 협력 객체를 쓰기 전에 거절하는지 확인한다. */
class IngestEntryPointOwnershipTest {

    static Stream<Arguments> entryPoints() {
        return Stream.of(
                Arguments.of(LhAnnouncementCatalogCollectionService.class, "collect", 0),
                Arguments.of(LhLeaseCatalogCollectionService.class, "collect", 1),
                Arguments.of(LhAnnouncementExternalCollectionService.class, "collect", 1),
                Arguments.of(BoardAnnouncementCollection.class, "collect", 0),
                Arguments.of(BoardAnnouncementRefinementService.class, "begin", 1),
                Arguments.of(LhHousingTypeHouseholdEnrichmentService.class, "enrichAll", 0),
                Arguments.of(LhAnnouncementRefinementService.class, "refineAll", 0),
                Arguments.of(LhAnnouncementPageCollectionService.class, "collect", 0),
                Arguments.of(FloorPlanRefinementService.class, "refineAll", 0),
                Arguments.of(LhRecruitmentResultCollectionService.class, "collect", 0),
                Arguments.of(KaptComplexCollectionService.class, "collect", 0),
                Arguments.of(KaptMaintenanceFeeCollectionService.class, "collect", 0),
                Arguments.of(MaintenanceFeeRefinementService.class, "refineAll", 0)
        );
    }

    @ParameterizedTest(name = "{0}.{1}")
    @MethodSource("entryPoints")
    void 실행_소유권_없이_부른_진입점은_거절한다(Class<?> service, String name, int parameterCount) throws Exception {
        Method entryPoint = Arrays.stream(service.getMethods())
                .filter(method -> method.getName().equals(name) && method.getParameterCount() == parameterCount)
                .findFirst().orElseThrow();
        // 협력 객체가 없으므로 소유권을 확인하기 전에 다른 일을 하면 거절 대신 다른 예외가 난다.
        Object instance = mock(service, CALLS_REAL_METHODS);

        assertThatThrownBy(() -> invoke(entryPoint, instance))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("수집·정제는 실행 소유권 안에서만 실행할 수 있습니다.");
    }

    private void invoke(Method entryPoint, Object instance) throws Throwable {
        try {
            entryPoint.invoke(instance, new Object[entryPoint.getParameterCount()]);
        } catch (InvocationTargetException exception) {
            throw exception.getCause();
        }
    }
}
