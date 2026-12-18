package com.toadzip.backend;

import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.announcement.configuration.AnnouncementAutomationProperties;
import com.toadzip.backend.announcement.domain.PdfExtractionInput.PublicationMode;
import com.toadzip.backend.ingest.collection.configuration.BoardAnnouncementProperties;
import com.toadzip.backend.ingest.collection.configuration.ExternalDataIngestProperties;
import com.toadzip.backend.ingest.collection.configuration.GhCollectionProperties;
import com.toadzip.backend.ingest.collection.configuration.IngestAutoCollectionProperties;
import com.toadzip.backend.ingest.collection.configuration.ShCollectionProperties;
import com.toadzip.backend.ingest.lh.collection.configuration.LhAnnouncementWindowProperties;
import com.toadzip.backend.location.configuration.JusoProperties;
import com.toadzip.backend.search.configuration.NaverSearchProperties;
import com.toadzip.backend.user.configuration.SocialOAuthProperties;
import java.time.Duration;
import java.time.Period;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.context.annotation.Configuration;

/** 설정 키 이름과 기본값, 필수 키 누락 시 기동 실패가 @Value로 읽던 때와 같은지 고정한다. */
class ConfigurationPropertiesBindingTest {

    private static final String[] REQUIRED = {
            "ingest.base-url.myhome-complex=https://complex.example",
            "ingest.base-url.myhome-announcement=https://announcement.example",
            "ingest.base-url.lh=https://lh.example",
            "ingest.lh-announcement-recent-ended-window=P30D",
            "ingest.lh-announcement-incremental-ended-window=P3D",
            "ingest.lh-announcement-catalog-window=P2Y",
            "ingest.auto-collection.interval=PT3H",
            "ingest.auto-collection.full-collection-interval=P7D",
            "announcement.auto-run.enabled=true",
            "announcement.pdf-publication.mode=SHADOW",
            "announcement.pdf-auto-extraction.max-in-flight=2",
            "app.user.oauth.success-url=https://front.example/explore",
            "app.user.oauth.failure-url=https://front.example/explore?login=failed"
    };

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
            .withUserConfiguration(Registered.class);

    @Test
    void 필수_키만_있으면_나머지는_기존_기본값으로_묶인다() {
        runner.withPropertyValues(REQUIRED).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(ExternalDataIngestProperties.class).baseUrl())
                    .isEqualTo(new ExternalDataIngestProperties.BaseUrl("https://complex.example",
                            "https://announcement.example", "https://lh.example"));
            assertThat(context.getBean(LhAnnouncementWindowProperties.class))
                    .isEqualTo(new LhAnnouncementWindowProperties(Period.ofDays(30), Period.ofDays(3), Period.ofYears(2)));
            assertThat(context.getBean(IngestAutoCollectionProperties.class))
                    .isEqualTo(new IngestAutoCollectionProperties(Duration.ofHours(3), Duration.ofDays(7)));
            assertThat(context.getBean(BoardAnnouncementProperties.class).refetchAfter()).isEqualTo(Duration.ofDays(7));
            assertThat(context.getBean(GhCollectionProperties.class))
                    .isEqualTo(new GhCollectionProperties(90, Duration.ofSeconds(1)));
            assertThat(context.getBean(ShCollectionProperties.class))
                    .isEqualTo(new ShCollectionProperties(90, Duration.ofSeconds(1)));
            AnnouncementAutomationProperties announcement = context.getBean(AnnouncementAutomationProperties.class);
            assertThat(announcement.autoRun().enabled()).isTrue();
            assertThat(announcement.pdfPublication().mode()).isEqualTo(PublicationMode.SHADOW);
            assertThat(announcement.pdfAutoExtraction().maxInFlight()).isEqualTo(2);
            assertThat(context.getBean(NaverSearchProperties.class)).isEqualTo(new NaverSearchProperties("", "", "", ""));
            assertThat(context.getBean(JusoProperties.class)).isEqualTo(new JusoProperties("", ""));
            assertThat(context.getBean(SocialOAuthProperties.class)).isEqualTo(new SocialOAuthProperties(
                    new SocialOAuthProperties.Client(null, null), new SocialOAuthProperties.Client(null, null), null,
                    "https://front.example/explore", "https://front.example/explore?login=failed"));
        });
    }

    @Test
    void 기본값이_있는_키와_선택_키도_기존_이름으로_읽는다() {
        runner.withPropertyValues(REQUIRED).withPropertyValues(
                "ingest.service-key=data-key",
                "ingest.board-announcement.refetch-after=3d",
                "ingest.gh.lookback-days=10", "ingest.gh.request-interval=2s",
                "ingest.sh.lookback-days=20", "ingest.sh.request-interval=3s",
                "app.search.naver-client-id=search-id", "app.search.naver-client-secret=search-secret",
                "app.search.naver-maps-api-key-id=maps-id", "app.search.naver-maps-api-key=maps-key",
                "app.location.juso-search-api-key=juso-search", "app.location.juso-coordinate-api-key=juso-coordinate",
                "app.user.oauth.google.client-id=google-id", "app.user.oauth.google.client-secret=google-secret",
                "app.user.oauth.kakao.client-id=kakao-id", "app.user.oauth.kakao.client-secret=kakao-secret",
                "app.user.oauth.redirect-base-url=https://api.example"
        ).run(context -> {
            assertThat(context.getBean(ExternalDataIngestProperties.class).serviceKey()).isEqualTo("data-key");
            assertThat(context.getBean(BoardAnnouncementProperties.class).refetchAfter()).isEqualTo(Duration.ofDays(3));
            assertThat(context.getBean(GhCollectionProperties.class))
                    .isEqualTo(new GhCollectionProperties(10, Duration.ofSeconds(2)));
            assertThat(context.getBean(ShCollectionProperties.class))
                    .isEqualTo(new ShCollectionProperties(20, Duration.ofSeconds(3)));
            assertThat(context.getBean(NaverSearchProperties.class))
                    .isEqualTo(new NaverSearchProperties("search-id", "search-secret", "maps-id", "maps-key"));
            assertThat(context.getBean(JusoProperties.class)).isEqualTo(new JusoProperties("juso-search", "juso-coordinate"));
            SocialOAuthProperties oauth = context.getBean(SocialOAuthProperties.class);
            assertThat(oauth.google()).isEqualTo(new SocialOAuthProperties.Client("google-id", "google-secret"));
            assertThat(oauth.kakao()).isEqualTo(new SocialOAuthProperties.Client("kakao-id", "kakao-secret"));
            assertThat(oauth.redirectBaseUrl()).isEqualTo("https://api.example");
        });
    }

    /** 필수 키마다, 그 키가 빠졌을 때 검증 오류가 찍히는 레코드 필드. 하위 묶음에 키가 하나뿐이면 묶음 자체가 비어 상위 필드에 찍힌다. */
    static Stream<Arguments> requiredKeys() {
        return Stream.of(
                Arguments.of(0, "baseUrl.myhomeComplex"), Arguments.of(1, "baseUrl.myhomeAnnouncement"),
                Arguments.of(2, "baseUrl.lh"), Arguments.of(3, "lhAnnouncementRecentEndedWindow"),
                Arguments.of(4, "lhAnnouncementIncrementalEndedWindow"), Arguments.of(5, "lhAnnouncementCatalogWindow"),
                Arguments.of(6, "interval"), Arguments.of(7, "fullCollectionInterval"),
                Arguments.of(8, "autoRun"), Arguments.of(9, "pdfPublication"), Arguments.of(10, "pdfAutoExtraction"),
                Arguments.of(11, "successUrl"), Arguments.of(12, "failureUrl"));
    }

    @Test
    void 필수_키_누락_검증은_필수_키를_빠짐없이_다룬다() {
        assertThat(requiredKeys()).hasSize(REQUIRED.length);
    }

    @ParameterizedTest
    @MethodSource("requiredKeys")
    void 필수_키가_하나라도_빠지면_그_키_때문에_기동이_실패한다(int missing, String field) {
        String[] properties = IntStream.range(0, REQUIRED.length).filter(index -> index != missing)
                .mapToObj(index -> REQUIRED[index]).toArray(String[]::new);

        runner.withPropertyValues(properties).run(context -> assertThat(context).getFailure()
                .hasStackTraceContaining("on field '" + field + "'"));
    }

    /** 문자열이 아닌 필수 키는 빈 값이면 null로 묶여 검증에 걸린다. 공개 모드는 예전 @Value가 null로 기동시키던 것을 이제 기동 단계에서 막는다. */
    static Stream<Arguments> blankRejectedKeys() {
        return Stream.of(
                Arguments.of("announcement.pdf-publication.mode", "pdfPublication"),
                Arguments.of("announcement.pdf-auto-extraction.max-in-flight", "pdfAutoExtraction"),
                Arguments.of("announcement.auto-run.enabled", "autoRun"),
                Arguments.of("ingest.auto-collection.interval", "interval"),
                Arguments.of("ingest.auto-collection.full-collection-interval", "fullCollectionInterval"),
                Arguments.of("ingest.lh-announcement-recent-ended-window", "lhAnnouncementRecentEndedWindow"),
                Arguments.of("ingest.lh-announcement-incremental-ended-window", "lhAnnouncementIncrementalEndedWindow"),
                Arguments.of("ingest.lh-announcement-catalog-window", "lhAnnouncementCatalogWindow"));
    }

    @ParameterizedTest
    @MethodSource("blankRejectedKeys")
    void 문자열이_아닌_필수_키를_빈_값으로_두면_기동이_실패한다(String key, String field) {
        runner.withPropertyValues(REQUIRED).withPropertyValues(key + "=").run(context -> assertThat(context)
                .getFailure().hasStackTraceContaining("on field '" + field + "'"));
    }

    @Test
    void 문자열_필수_키는_예전처럼_빈_값으로_기동한다() {
        runner.withPropertyValues(REQUIRED).withPropertyValues(
                "ingest.base-url.myhome-complex=", "ingest.base-url.myhome-announcement=", "ingest.base-url.lh=",
                "app.user.oauth.success-url=", "app.user.oauth.failure-url="
        ).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(ExternalDataIngestProperties.class).baseUrl())
                    .isEqualTo(new ExternalDataIngestProperties.BaseUrl("", "", ""));
            SocialOAuthProperties oauth = context.getBean(SocialOAuthProperties.class);
            assertThat(oauth.successUrl()).isEmpty();
            assertThat(oauth.failureUrl()).isEmpty();
        });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties({ExternalDataIngestProperties.class, LhAnnouncementWindowProperties.class,
            IngestAutoCollectionProperties.class, BoardAnnouncementProperties.class, GhCollectionProperties.class,
            ShCollectionProperties.class, AnnouncementAutomationProperties.class, NaverSearchProperties.class,
            JusoProperties.class, SocialOAuthProperties.class})
    static class Registered {
    }
}
