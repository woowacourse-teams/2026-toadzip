package com.toadzip.backend.ingest.refinement;

import static com.toadzip.backend.TestInstants.FIXED_NOW;
import static com.toadzip.backend.ingest.collection.fixture.ShAnnouncementFixtures.detail;
import static com.toadzip.backend.ingest.collection.fixture.ShAnnouncementFixtures.mainList;
import static com.toadzip.backend.ingest.gh.collection.domain.GhAnnouncementBoard.RENTAL_HOUSE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.toadzip.backend.announcement.domain.AgencyAnnouncementSnapshot;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.SourceKey;
import com.toadzip.backend.announcement.fixture.AnnouncementStateChanges;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.ingest.collection.board.service.BoardAnnouncementCollection;
import com.toadzip.backend.ingest.collection.fixture.GhAnnouncementFixtures;
import com.toadzip.backend.ingest.collection.fixture.GhAnnouncementFixtures.Row;
import com.toadzip.backend.ingest.collection.fixture.LhSourceViews;
import com.toadzip.backend.ingest.collection.fixture.dto.LhAnnouncementCatalogPage.Entry;
import com.toadzip.backend.ingest.collection.fixture.repository.LhCatalogStorageFixtures;
import com.toadzip.backend.ingest.collection.fixture.repository.LhStorageFixtures;
import com.toadzip.backend.ingest.gh.collection.domain.GhAnnouncementSource;
import com.toadzip.backend.ingest.gh.collection.repository.GhAnnouncementExternalRepository;
import com.toadzip.backend.ingest.gh.collection.repository.GhAnnouncementSourceRepository;
import com.toadzip.backend.ingest.gh.refinement.service.GhRefinementTestSupport;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.domain.LhAnnouncementCatalogSnapshot;
import com.toadzip.backend.ingest.lh.collection.detail.domain.LhAnnouncementDetailSourceSnapshot;
import com.toadzip.backend.ingest.lh.collection.dto.LhAnnouncementRequest;
import com.toadzip.backend.ingest.lh.refinement.service.LhAnnouncementRefinementService;
import com.toadzip.backend.ingest.pipeline.service.IngestExecutionExtension;
import com.toadzip.backend.ingest.refinement.domain.AgencyAnnouncementTranslation;
import com.toadzip.backend.ingest.refinement.domain.RevisionRule;
import com.toadzip.backend.ingest.refinement.dto.AnnouncementRefinementReport;
import com.toadzip.backend.ingest.refinement.service.AgencyAnnouncementTranslator;
import com.toadzip.backend.ingest.refinement.service.BoardRefinementSource;
import com.toadzip.backend.ingest.sh.collection.domain.ShAnnouncementSource;
import com.toadzip.backend.ingest.sh.collection.repository.ShAnnouncementExternalRepository;
import com.toadzip.backend.ingest.sh.collection.repository.ShAnnouncementSourceRepository;
import com.toadzip.backend.ingest.refinement.service.BoardAnnouncementRefinementService;
import com.toadzip.backend.ingest.sh.refinement.service.ShRefinementTestSupport;
import com.toadzip.backend.ingest.sh.translation.ShAnnouncementTranslator;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 기관(LH·SH·GH)이 달라도 정제가 지켜야 하는 규칙을 같은 시나리오로 확인한다. 기관마다 원천을 넣고 바꾸는 방법만 다르고, 원천이 바뀐 뒤 공고가
 * 어떻게 되는지는 같아야 한다. 기관 정제를 하나로 합치는 리팩터링이 이 규칙을 바꾸지 않았는지 지킨다.
 */
@ExtendWith(IngestExecutionExtension.class)
@SpringBootTest(properties = {
        "ingest.sh.request-interval=0s", "ingest.sh.lookback-days=0",
        "ingest.gh.request-interval=0s", "ingest.gh.lookback-days=0"})
@ActiveProfiles("test")
class AgencyAnnouncementRefinementContractTest {

    private static final String ORIGINAL_NAME = "다산 행복주택 입주자 모집";
    private static final String RENAMED_AT_SOURCE = "[정정] 다산 행복주택 입주자 모집";
    private static final String ADMIN_NAME = "관리자가 고친 공고명";

    @Autowired private AnnouncementRepository announcements;
    @Autowired private TransactionTemplate transactions;
    @Autowired private JdbcClient jdbc;
    @Autowired private LhAnnouncementRefinementService lhRefinement;
    @Autowired private LhCatalogStorageFixtures lhCatalog;
    @Autowired private LhStorageFixtures lhStorage;
    @Autowired private BoardRefinementSource<ShAnnouncementSource> shRefiner;
    @Autowired private BoardAnnouncementRefinementService boardRefinement;
    @Autowired @Qualifier("shAnnouncementCollection") private BoardAnnouncementCollection shCollection;
    @Autowired private ShAnnouncementSourceRepository shSources;
    @Autowired private BoardRefinementSource<GhAnnouncementSource> ghRefiner;
    @Autowired @Qualifier("ghAnnouncementCollection") private BoardAnnouncementCollection ghCollection;
    @Autowired private GhAnnouncementSourceRepository ghSources;
    @MockitoBean private ShAnnouncementExternalRepository shExternal;
    @MockitoBean private GhAnnouncementExternalRepository ghExternal;

    private AnnouncementStateChanges states;

    @BeforeEach
    void setUp() {
        jdbc.sql("""
                TRUNCATE announcements, lh_announcement_catalog_entries, lh_announcement_query_sources,
                    sh_announcement_source, gh_announcement_source, admin_data_changes, notification_outbox_events,
                    announcement_refinement_failures CASCADE
                """).update();
        states = new AnnouncementStateChanges(announcements, transactions);
        when(ghExternal.fetchHousingTypeDetail(any(), any())).thenAnswer(invocation ->
                GhAnnouncementFixtures.housingTypeDetail(invocation.<Map<String, String>>getArgument(1).get("houseTyCd")));
    }

    @ParameterizedTest
    @EnumSource(Agency.class)
    void 손대지_않은_공고는_원천_공고명을_따라간다(Agency agency) {
        AgencySource source = source(agency);
        source.arrive(ORIGINAL_NAME);

        source.renameAtSource(RENAMED_AT_SOURCE);
        source.refine();

        Announcement announcement = announcement(source);
        assertThat(announcement.getName()).isEqualTo(RENAMED_AT_SOURCE);
        assertThat(announcement.isSourceReviewRequired()).isFalse();
        // 모든 기관이 미확정으로 들어오고, 손대지 않은 동안 원천을 따른다.
        assertThat(announcement.isPublished()).isFalse();
    }

    @ParameterizedTest
    @EnumSource(Agency.class)
    void 관리자가_고친_공고는_원천_공고명으로_덮지_않고_원천_확인이_필요하다고_표시한다(Agency agency) {
        AgencySource source = source(agency);
        source.arrive(ORIGINAL_NAME);
        // 관리자는 공고명만 바꾼다. 원천과 달라진 것이 공고명뿐이라 원천 확인 표시는 공고명 차이에서 나온다.
        states.applyBySource(source.identifier(), AnnouncementStateChanges.revisedByAdmin(fixture -> fixture.name(ADMIN_NAME)));

        source.renameAtSource(RENAMED_AT_SOURCE);
        source.refine();

        Announcement announcement = announcement(source);
        assertThat(announcement.getName()).isEqualTo(ADMIN_NAME);
        assertThat(announcement.isSourceReviewRequired()).isTrue();
    }

    @ParameterizedTest
    @EnumSource(Agency.class)
    void 정본을_확정한_공고는_원천_공고명으로_덮지_않고_원천_확인이_필요하다고_표시한다(Agency agency) {
        AgencySource source = source(agency);
        source.arrive(ORIGINAL_NAME);
        states.applyBySource(source.identifier(), a -> a.confirmSupply(FIXED_NOW));

        source.renameAtSource(RENAMED_AT_SOURCE);
        source.refine();

        Announcement announcement = announcement(source);
        assertThat(announcement.getName()).isEqualTo(ORIGINAL_NAME);
        assertThat(announcement.isSourceReviewRequired()).isTrue();
    }

    /**
     * 공개(확정)만 된 공고도 사람이 확인한 값이라 원천 공고명으로 덮지 않는다. 공개에 필요한 값 가운데 원천이 주지 않은 것만 채워, 원천 확인
     * 표시가 공고명 차이에서만 나오게 한다.
     */
    @ParameterizedTest
    @EnumSource(Agency.class)
    void 공개됐지만_관리자_수정과_정본_확정이_없는_공고는_원천_공고명으로_덮지_않고_원천_확인이_필요하다고_표시한다(Agency agency) {
        AgencySource source = source(agency);
        source.arrive(ORIGINAL_NAME);
        jdbc.sql("""
                UPDATE announcements SET lifecycle_state = 'CONFIRMED',
                    application_start_date = coalesce(application_start_date, DATE '2026-12-01'),
                    application_end_date = coalesce(application_end_date, DATE '2026-12-05'),
                    winner_announcement_date = coalesce(winner_announcement_date, DATE '2027-01-15'),
                    supply_type = coalesce(supply_type, 'HAPPY_HOUSING'),
                    recruitment_type = coalesce(recruitment_type, 'NEW')
                WHERE source_announcement_identifier = :identifier
                """).param("identifier", source.identifier()).update();

        source.renameAtSource(RENAMED_AT_SOURCE);
        source.refine();

        Announcement announcement = announcement(source);
        assertThat(announcement.isPublished()).isTrue();
        assertThat(announcement.isAdminModified()).isFalse();
        assertThat(announcement.isSupplyConfirmed()).isFalse();
        assertThat(announcement.getName()).isEqualTo(ORIGINAL_NAME);
        assertThat(announcement.isSourceReviewRequired()).isTrue();
    }

    @ParameterizedTest
    @EnumSource(Agency.class)
    void 관리자가_확인한_원천이_그대로면_원천_확인을_다시_표시하지_않는다(Agency agency) {
        AgencySource source = source(agency);
        source.arrive(ORIGINAL_NAME);
        states.applyBySource(source.identifier(), a -> a.confirmSupply(FIXED_NOW));
        source.renameAtSource(RENAMED_AT_SOURCE);
        source.refine();
        states.applyBySource(source.identifier(), a -> a.acknowledgeSourceReview(FIXED_NOW));

        source.refine();

        Announcement announcement = announcement(source);
        assertThat(announcement.getName()).isEqualTo(ORIGINAL_NAME);
        assertThat(announcement.isSourceReviewRequired()).isFalse();
    }

    @ParameterizedTest
    @EnumSource(Agency.class)
    void 휴지통에_넣은_공고는_원천이_바뀌어도_되살리거나_고치지_않고_원천_확인도_표시하지_않는다(Agency agency) {
        AgencySource source = source(agency);
        source.arrive(ORIGINAL_NAME);
        states.applyBySource(source.identifier(), a -> a.moveToTrash(FIXED_NOW));

        source.renameAtSource(RENAMED_AT_SOURCE);
        source.refine();

        Announcement announcement = announcement(source);
        assertThat(announcement.isAdminDeleted()).isTrue();
        assertThat(announcement.getName()).isEqualTo(ORIGINAL_NAME);
        assertThat(announcement.isSourceReviewRequired()).isFalse();
        assertThat(announcements.count()).isOne();
    }

    private Announcement announcement(AgencySource source) {
        return announcements.findBySourceAnnouncementIdentifier(source.identifier()).orElseThrow();
    }

    private AgencySource source(Agency agency) {
        return switch (agency) {
            case LH -> new LhSource();
            case SH -> new ShSource();
            case GH -> new GhSource();
        };
    }

    enum Agency {
        LH, SH, GH
    }

    /** 기관마다 다른 것은 원천을 넣고 바꾸는 방법뿐이다. */
    /** 게시판 원천은 이 세 값을 반드시 저장해 실제로는 생기지 않지만, 생기면 LH와 같이 실패가 아니라 보류다. */
    @Test
    void 공고명이_없는_게시판_원천은_실패가_아니라_보류로_세고_공고를_만들지_않는다() {
        var translator = new AgencyAnnouncementTranslator<String>() {
            @Override
            public AgencyCode agency() {
                return AgencyCode.SH;
            }

            @Override
            public RevisionRule revisionRule() {
                return ShAnnouncementTranslator.REVISION_RULE;
            }

            @Override
            public Optional<AgencyAnnouncementTranslation> translate(String seq) {
                return Optional.of(new AgencyAnnouncementTranslation(SourceKey.of(AgencyCode.SH, seq),
                        new AgencyAnnouncementSnapshot(null, LocalDate.now(), "https://example.com/" + seq, null, null,
                                null, null, List.of()), null, null));
            }
        };
        var run = boardRefinement.begin(BoardRefinementSource.of(translator, seq -> "SH:" + seq, seqs -> seqs));

        run.refinePage(List.of("900"));
        run.finish(true);

        AnnouncementRefinementReport report = run.report();
        assertThat(report.targetCount()).isOne();
        assertThat(report.held()).containsExactly(Map.entry("VALUES_MISSING", 1));
        assertThat(report.failed()).isZero();
        assertThat(announcements.findAllFollowing("SH:900")).isEmpty();
    }

    private interface AgencySource {

        /** 원천을 처음 받아 정제한다. */
        void arrive(String name);

        /** 원천의 공고명만 바꾼다(정제는 하지 않는다). */
        void renameAtSource(String name);

        void refine();

        String identifier();
    }

    private final class LhSource implements AgencySource {

        private static final String PAN_ID = "P1";
        private static final DateTimeFormatter CATALOG_DATE = DateTimeFormatter.ofPattern("yyyy.MM.dd");
        private static final DateTimeFormatter COMPACT_DATE = DateTimeFormatter.BASIC_ISO_DATE;

        @Override
        public void arrive(String name) {
            renameAtSource(name);
            LocalDate today = LocalDate.now();
            lhStorage.replaceDetails(PAN_ID, new LhAnnouncementRequest(PAN_ID, "03", "06", "10", "063")
                    .requestDescription(), List.of(
                    LhSourceViews.detail(0, PAN_ID, new LhAnnouncementDetailSourceSnapshot("COMPLEX", "다산 행복주택",
                            "경기도 남양주시 다산순환로 100", null, "100", null, null, null, null, null, null, null,
                            null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                            null, null, null)),
                    LhSourceViews.detail(1, PAN_ID, new LhAnnouncementDetailSourceSnapshot("SCHEDULE", "다산 행복주택",
                            null, null, null, null, null, null, null, null, today.plusDays(1).format(COMPACT_DATE),
                            today.plusDays(3).format(COMPACT_DATE), today.plusDays(20).format(COMPACT_DATE), null,
                            null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                            null))));
            refine();
        }

        @Override
        public void renameAtSource(String name) {
            LocalDate noticeDate = LocalDate.now().minusDays(1);
            lhCatalog.store(List.of(new Entry(new LhAnnouncementCatalogSnapshot(PAN_ID, "03", "06", "10", "063", name,
                    "공고중", noticeDate.format(CATALOG_DATE), noticeDate.format(CATALOG_DATE),
                    LocalDate.now().plusDays(10).format(CATALOG_DATE), "https://apply.lh.or.kr/" + PAN_ID, ""),
                    "{}")));
        }

        @Override
        public void refine() {
            assertThat(lhRefinement.refineAll().failed()).isZero();
        }

        @Override
        public String identifier() {
            return "LH:" + PAN_ID;
        }
    }

    private final class ShSource implements AgencySource {

        @Override
        public void arrive(String name) {
            var document = Jsoup.parse(mainList());
            document.select("#listTb tbody > tr").get(1).remove();
            document.selectFirst("#mainform .mentcount strong").text("1");
            when(shExternal.fetchList(1)).thenReturn(document.html());
            when(shExternal.fetchDetail("100")).thenReturn(detail());
            shCollection.collect();
            renameAtSource(name);
            refine();
        }

        @Override
        public void renameAtSource(String name) {
            jdbc.sql("UPDATE sh_announcement_source SET title = ? WHERE seq = '100'").param(name).update();
        }

        @Override
        public void refine() {
            assertThat(ShRefinementTestSupport.refineAll(boardRefinement, shRefiner, shSources).failed()).isZero();
        }

        @Override
        public String identifier() {
            return "SH:100";
        }
    }

    private final class GhSource implements AgencySource {

        @Override
        public void arrive(String name) {
            Row row = new Row("801", "행복주택", name, "2026-07-10");
            when(ghExternal.fetchList(RENTAL_HOUSE, 1)).thenReturn(GhAnnouncementFixtures.list(RENTAL_HOUSE, 1, 1, row));
            when(ghExternal.fetchDetail(RENTAL_HOUSE, "801", "01")).thenReturn(GhAnnouncementFixtures.detail(RENTAL_HOUSE,
                    row));
            ghCollection.collect();
            refine();
        }

        @Override
        public void renameAtSource(String name) {
            jdbc.sql("UPDATE gh_announcement_source SET title = ? WHERE pbanc_no = '801'").param(name).update();
        }

        @Override
        public void refine() {
            assertThat(GhRefinementTestSupport.refineAll(boardRefinement, ghRefiner, ghSources).failed()).isZero();
        }

        @Override
        public String identifier() {
            return "GH:801";
        }
    }
}
