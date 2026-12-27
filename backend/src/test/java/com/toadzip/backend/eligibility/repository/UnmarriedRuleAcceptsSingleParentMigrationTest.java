package com.toadzip.backend.eligibility.repository;

import static com.toadzip.backend.eligibility.BasicComparisonFixtures.age;
import static com.toadzip.backend.eligibility.BasicComparisonFixtures.equal;
import static com.toadzip.backend.eligibility.BasicComparisonFixtures.region;
import static com.toadzip.backend.eligibility.domain.ProfileField.BIRTH_DATE;
import static com.toadzip.backend.eligibility.domain.ProfileField.FAMILY_TYPE;
import static com.toadzip.backend.eligibility.domain.ProfileField.IS_UNIVERSITY_STUDENT;
import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.eligibility.EligibilityFixtures;
import com.toadzip.backend.eligibility.domain.EligibilityContent;
import com.toadzip.backend.eligibility.domain.EligibilityContent.EligibilityPath;
import com.toadzip.backend.eligibility.domain.EligibilityContent.PathKind;
import com.toadzip.backend.eligibility.domain.EligibilityContent.ProfileCheck;
import com.toadzip.backend.eligibility.domain.ProfileRule;
import com.toadzip.backend.eligibility.domain.ProfileRule.Combination;
import com.toadzip.backend.eligibility.domain.StoredEligibilityRuleSet;
import com.toadzip.backend.global.config.PostgresTestDatabases;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import tools.jackson.databind.json.JsonMapper;

/**
 * V20261222_01이 이미 저장된 신청자격에서 '혼인 중이 아닐 것'(미혼) 조건만 한부모도 받게 바꾸는지 본다. 공고문에서 추출한 조건과 관리자가 직접
 * 더한 조건을 모두 바꾼다. 원본 JSON과 경로 투영이 함께 바뀌고, 바뀐 공개본의 공고만 다시 판정하며, 나머지 내용은 그대로여야 한다.
 */
class UnmarriedRuleAcceptsSingleParentMigrationTest {
    private static final Instant SAVED_AT = Instant.parse("2026-12-20T00:00:00Z");
    private static final ProfileRule UNMARRIED = equal(FAMILY_TYPE, "UNMARRIED");
    private static final ProfileRule SINGLE_PARENT = equal(FAMILY_TYPE, "SINGLE_PARENT");
    private static final ProfileRule COUPLE = equal(FAMILY_TYPE, "COUPLE_OR_ENGAGED");
    private static final ProfileRule STUDENT = equal(IS_UNIVERSITY_STUDENT, "true");
    private static final ProfileRule NOT_MARRIED = any(UNMARRIED, SINGLE_PARENT);

    private final EligibilityJsonCodec codec = new EligibilityJsonCodec(
            JsonMapper.builder().addModule(new ProfileRuleJsonModule()).build(), null);

    @Test
    void 저장된_미혼_조건만_한부모도_받게_바꾸고_바뀐_공개본의_공고만_다시_판정한다() throws Exception {
        String database = "unmarried_rule_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection admin = connect("postgres"); Statement statement = admin.createStatement()) {
            statement.execute("CREATE DATABASE " + database);
            try {
                migration(database).target("20261221.03").load().migrate();
                JdbcClient jdbc = JdbcClient.create(
                        new DriverManagerDataSource(url(database), "toadzip_test", "toadzip_test"));
                EligibilityRuleSetRepository ruleSets = new EligibilityRuleSetRepository(jdbc);
                announcements(jdbc);
                // 공고 1: 공개본과 그 뒤에 복사해 고치던 초안. 2: 바꿀 조건이 없는 공개본. 3: 바꿀 조건이 있는 초안뿐.
                publish(jdbc, ruleSets, 1, before());
                draft(jdbc, ruleSets, 1, before());
                publish(jdbc, ruleSets, 2, unaffected());
                draft(jdbc, ruleSets, 3, before());
                olderShapes(jdbc);
                jdbc.sql("UPDATE comparison_notice_rechecks SET state = 'DONE'").update();
                Map<StoredEligibilityRuleSet, EligibilityContent> stored = Map.of(
                        ruleSets.find(1, "PUBLISHED").orElseThrow(), after(),
                        ruleSets.find(1, "DRAFT").orElseThrow(), after(),
                        ruleSets.find(3, "DRAFT").orElseThrow(), content(List.of(), youthAfter()));
                StoredEligibilityRuleSet kept = ruleSets.find(2, "PUBLISHED").orElseThrow();
                List<Long> generations = generations(jdbc);

                Flyway flyway = migration(database).target("20261222.01").load();
                assertThat(flyway.migrate().migrationsExecuted).isEqualTo(1);
                flyway.validate();

                for (StoredEligibilityRuleSet previous : stored.keySet()) {
                    StoredEligibilityRuleSet current =
                            ruleSets.find(previous.announcementId(), previous.status()).orElseThrow();
                    assertThat(codec.content(current.content(), current.schemaVersion()))
                            .isEqualTo(stored.get(previous));
                    // 열어 둔 화면이 예전 조건으로 덮어쓰지 못하게 revision을 올린다. 다시 공개하거나 저장한 것은 아니므로 나머지는 둔다.
                    assertThat(current).usingRecursiveComparison().ignoringFields("content", "revision")
                            .isEqualTo(previous);
                    assertThat(current.revision()).isEqualTo(previous.revision() + 1);
                }
                assertThat(ruleSets.find(2, "PUBLISHED")).contains(kept);
                assertThat(ruleSets.find(3, "DRAFT").orElseThrow().content()).doesNotContain("commonChecks");
                assertThat(jdbc.sql("""
                        SELECT count(*) FROM basic_comparison_rule_sets r
                        CROSS JOIN LATERAL jsonb_array_elements(r.content->'paths') path
                        LEFT JOIN comparison_paths p ON p.rule_set_id = r.id AND p.path_key = path->>'id'
                        WHERE p.checks IS DISTINCT FROM path->'checks'
                        """).query(Long.class).single()).isZero();
                assertThat(jdbc.sql("SELECT state FROM comparison_notice_rechecks ORDER BY announcement_id")
                        .query(String.class).list()).containsExactly("PENDING", "DONE", "DONE");
                List<Long> rechecked = generations(jdbc);
                assertThat(rechecked.get(0)).isGreaterThan(generations.get(0));
                assertThat(rechecked.subList(1, 3)).isEqualTo(generations.subList(1, 3));
            } finally {
                statement.execute("DROP DATABASE IF EXISTS " + database + " WITH (FORCE)");
            }
        }
    }

    private static EligibilityContent before() {
        return content(List.of(check("common-1", UNMARRIED), check("common-2", region("41"))),
                List.of(check("youth-1", UNMARRIED),
                        check("youth-2", all(age(BIRTH_DATE, 19, 39), any(all(UNMARRIED, STUDENT), COUPLE))),
                        check("youth-3", any(UNMARRIED, COUPLE)),
                        check("youth-4", any(UNMARRIED, STUDENT)),
                        check("youth-5", NOT_MARRIED),
                        conditional("youth-6", age(BIRTH_DATE, 19, 39)),
                        named("manual-youth-1", "가족 형태 미혼", UNMARRIED)));
    }

    private static EligibilityContent after() {
        return content(List.of(check("common-1", NOT_MARRIED), check("common-2", region("41"))), youthAfter());
    }

    private static List<ProfileCheck> youthAfter() {
        return List.of(check("youth-1", NOT_MARRIED),
                check("youth-2", all(age(BIRTH_DATE, 19, 39), any(all(NOT_MARRIED, STUDENT), COUPLE))),
                check("youth-3", any(UNMARRIED, COUPLE, SINGLE_PARENT)),
                check("youth-4", any(UNMARRIED, STUDENT, SINGLE_PARENT)),
                check("youth-5", NOT_MARRIED),
                // 적용 조건을 넓히면 한부모에게 조건이 더 붙어 오히려 좁아지므로 그대로 둔다.
                conditional("youth-6", age(BIRTH_DATE, 19, 39)),
                // 관리자가 직접 더한 조건의 이름은 조건 문장이므로 함께 바꾼다.
                named("manual-youth-1", "가족 형태 미혼 또는 한부모", NOT_MARRIED));
    }

    private static EligibilityContent unaffected() {
        return content(List.of(), List.of(check("youth-1", NOT_MARRIED), check("youth-2", COUPLE),
                conditional("youth-3", STUDENT), named("manual-youth-1", "가족 형태 부부·예비부부", COUPLE)));
    }

    /** 신혼부부 경로는 조건이 없고(빈 목록 유지), 청년 경로와 공통 조건만 바꿔 넣는다. */
    private static EligibilityContent content(List<ProfileCheck> common, List<ProfileCheck> youth) {
        EligibilityContent base = EligibilityFixtures.d01();
        return new EligibilityContent(base.metadata(), base.documents(), base.evidences(), base.supplyUnits(),
                List.of(new EligibilityPath("newlywed", "신혼부부", PathKind.APPLICATION, List.of()),
                        new EligibilityPath("youth", "청년", PathKind.APPLICATION, youth)),
                base.options(), base.guidances(), base.quantities(), base.rentOffers(), base.schedules(), common,
                base.qualifications());
    }

    private static ProfileCheck check(String id, ProfileRule rule) {
        return named(id, "공고 원문 " + id, rule);
    }

    private static ProfileCheck named(String id, String label, ProfileRule rule) {
        return new ProfileCheck(id, label, rule, null, null, List.of("source"));
    }

    private static ProfileCheck conditional(String id, ProfileRule rule) {
        return new ProfileCheck(id, "공고 원문 " + id, rule, UNMARRIED, null, List.of("source"));
    }

    private static ProfileRule any(ProfileRule... children) {
        return new Combination(Combination.Kind.ANY, List.of(children));
    }

    private static ProfileRule all(ProfileRule... children) {
        return new Combination(Combination.Kind.ALL, List.of(children));
    }

    private static void announcements(JdbcClient jdbc) {
        jdbc.sql("""
                INSERT INTO announcements (id, name, original_url, posted_date, provider, source_announcement_identifier,
                    followed_source_key, status, view_count, lifecycle_state)
                SELECT id, '공고 ' || id, 'https://example.com/' || id, DATE '2026-12-15', 'LH', 'LH:' || id, 'LH:' || id,
                    'ORIGINAL', 0, 'UNCONFIRMED'
                FROM generate_series(1, 3) id
                """).update();
    }

    /** 앱이 읽을 수 있는 다른 모양: 공통 조건 칸이 없거나(공고 3) 널인(공고 2) 내용, 하위 조건 칸이 없거나 널인 판정식(공고 2의 youth-2·3). */
    private static void olderShapes(JdbcClient jdbc) {
        jdbc.sql("""
                UPDATE basic_comparison_rule_sets SET content = content - 'commonChecks', schema_version = 2
                WHERE announcement_id = 3
                """).update();
        jdbc.sql("""
                UPDATE basic_comparison_rule_sets SET content = jsonb_set(jsonb_set(
                    content #- '{paths,1,checks,1,rule,children}', '{paths,1,checks,2,rule,children}', 'null'),
                    '{commonChecks}', 'null')
                WHERE announcement_id = 2
                """).update();
        jdbc.sql("""
                UPDATE comparison_paths p SET checks = r.content #> '{paths,1,checks}'
                FROM basic_comparison_rule_sets r
                WHERE r.id = p.rule_set_id AND r.announcement_id = 2 AND p.path_key = 'youth'
                """).update();
    }

    private void publish(JdbcClient jdbc, EligibilityRuleSetRepository ruleSets, long announcement,
            EligibilityContent content) {
        ruleSets.publish(draft(jdbc, ruleSets, announcement, content), 1, SAVED_AT);
    }

    private long draft(JdbcClient jdbc, EligibilityRuleSetRepository ruleSets, long announcement,
            EligibilityContent content) {
        long id = ruleSets.insertDraft(announcement, codec.write(content), SAVED_AT).id();
        new EligibilityStructureRepository(jdbc).replace(id);
        return id;
    }

    private static List<Long> generations(JdbcClient jdbc) {
        return jdbc.sql("SELECT generation FROM comparison_notice_rechecks ORDER BY announcement_id")
                .query(Long.class).list();
    }

    private FluentConfiguration migration(String database) {
        return Flyway.configure().dataSource(url(database), "toadzip_test", "toadzip_test")
                .locations("classpath:db/migration");
    }

    private Connection connect(String database) throws SQLException {
        return DriverManager.getConnection(url(database), "toadzip_test", "toadzip_test");
    }

    private String url(String database) {
        return PostgresTestDatabases.primaryUrl(database);
    }
}
