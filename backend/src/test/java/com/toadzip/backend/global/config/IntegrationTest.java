package com.toadzip.backend.global.config;

import com.toadzip.backend.announcement.attachment.repository.external.AnnouncementAttachmentClient;
import com.toadzip.backend.announcement.supply.repository.SupplyRowRepository;
import com.toadzip.backend.correction.extraction.repository.PdfExtractionJobRepository;
import com.toadzip.backend.correction.publication.repository.PdfPublicationDecisions;
import com.toadzip.backend.datachange.repository.AdminDataChangeRepository;
import com.toadzip.backend.housing.repository.ComplexDetailQueryRepository;
import com.toadzip.backend.housing.repository.HousingTypeRepository;
import com.toadzip.backend.ingest.gh.collection.repository.GhAnnouncementExternalRepository;
import com.toadzip.backend.ingest.kapt.repository.KaptClient;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.repository.LhAnnouncementCatalogApiRepository;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.repository.LhAnnouncementCatalogSourceReader;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.service.LhAnnouncementCatalogCollectionService;
import com.toadzip.backend.ingest.lh.collection.leasecatalog.repository.LhLeaseCatalogApiRepository;
import com.toadzip.backend.ingest.lh.collection.leasecatalog.service.LhLeaseCatalogCollectionService;
import com.toadzip.backend.ingest.lh.collection.repository.LhAnnouncementQueryApiRepository;
import com.toadzip.backend.ingest.lh.refinement.service.LhScheduleAttachmentWriter;
import com.toadzip.backend.ingest.pipeline.service.DataPipelineRunner;
import com.toadzip.backend.ingest.sh.collection.repository.ShAnnouncementExternalRepository;
import com.toadzip.backend.ingest.lh.floorplan.repository.LhAnnouncementPageClient;
import com.toadzip.backend.ingest.lh.result.repository.LhRecruitmentResultClient;
import com.toadzip.backend.location.repository.external.JusoAddressClient;
import com.toadzip.backend.location.repository.external.NaverGeocodingClient;
import com.toadzip.backend.notification.delivery.repository.NotificationOutboxRepository;
import com.toadzip.backend.notification.delivery.repository.NotificationScheduleRepository;
import com.toadzip.backend.privacy.repository.AnalyticsConsentRepository;
import com.toadzip.backend.privacy.repository.ConsentEventRepository;
import com.toadzip.backend.privacy.repository.PrivacyRetentionRepository;
import com.toadzip.backend.search.repository.NaverLocationSearchRepository;
import com.toadzip.backend.streetview.service.StreetViewAttemptTracker;
import com.toadzip.backend.streetview.service.StreetViewEventAdmission;
import com.toadzip.backend.user.service.AdminAuthenticationAuditService;
import com.toadzip.backend.writeownership.repository.WriteOwnershipLock;
import com.toadzip.backend.writeownership.service.WriteOwnershipService;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.concurrent.Executor;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * 통합 테스트가 같은 구성으로 컨텍스트 하나를 나눠 쓰게 한다. 설정·대역이 하나라도 다르면 Spring이 컨텍스트를 새로 띄우므로 이 어노테이션만
 * 붙이고, 테스트별 {@code @MockitoBean}·Clock 설정을 두지 않는다. 우리 서버 밖으로 요청을 보내는 빈은 어떤 테스트에서도 실제로 부르면 안 되므로
 * 여기서 대역으로 바꾸고, 테스트는 주입받아 스텁한다.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Inherited
@SpringBootTest(properties = "spring.main.web-application-type=servlet")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(IntegrationTestConfiguration.class)
@MockitoBean(types = {
        LhAnnouncementQueryApiRepository.class,
        LhAnnouncementCatalogApiRepository.class,
        LhLeaseCatalogApiRepository.class,
        GhAnnouncementExternalRepository.class,
        ShAnnouncementExternalRepository.class,
        LhAnnouncementPageClient.class,
        LhRecruitmentResultClient.class,
        KaptClient.class,
        AnnouncementAttachmentClient.class,
        NaverLocationSearchRepository.class,
        NaverGeocodingClient.class
})
// 실패 주입·호출 확인이 필요한 내부 빈은 스파이로 둔다. 스텁하지 않으면 실제로 동작하므로 다른 테스트의 협력 객체는 그대로다.
@MockitoSpyBean(types = {
        WriteOwnershipService.class,
        WriteOwnershipLock.class,
        DataPipelineRunner.class,
        LhAnnouncementCatalogCollectionService.class,
        LhLeaseCatalogCollectionService.class,
        LhAnnouncementCatalogSourceReader.class,
        LhScheduleAttachmentWriter.class,
        NotificationOutboxRepository.class,
        NotificationScheduleRepository.class,
        SupplyRowRepository.class,
        HousingTypeRepository.class,
        ComplexDetailQueryRepository.class,
        AdminDataChangeRepository.class,
        AdminAuthenticationAuditService.class,
        PdfPublicationDecisions.class,
        PdfExtractionJobRepository.class,
        AnalyticsConsentRepository.class,
        ConsentEventRepository.class,
        PrivacyRetentionRepository.class,
        StreetViewEventAdmission.class,
        StreetViewAttemptTracker.class
})
// 주소 검색 클라이언트는 테스트에 API 키가 없어 요청을 보내기 전에 사용할 수 없음으로 답하고, 그 응답을 확인하는 테스트가 있어 스파이로 둔다.
@MockitoSpyBean(types = JusoAddressClient.class)
@MockitoSpyBean(name = "dataPipelineExecutor", types = Executor.class)
// 패키지 밖에서 클래스로 참조할 수 없는 빈은 이름으로 스파이한다.
@MockitoSpyBean(name = "lhAnnouncementRefiner", types = Object.class)
@MockitoSpyBean(name = "lhAnnouncementComplexLinker", types = Object.class)
public @interface IntegrationTest {
}
