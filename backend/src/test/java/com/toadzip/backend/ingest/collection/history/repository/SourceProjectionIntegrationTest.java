package com.toadzip.backend.ingest.collection.history.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.ingest.lh.collection.detail.repository.LhAnnouncementDetailSourceReader;
import com.toadzip.backend.ingest.lh.collection.domain.LhAnnouncementQuery;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@DataJpaTest(showSql = false)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(LhAnnouncementDetailSourceReader.class)
@ActiveProfiles("test")
@Transactional
class SourceProjectionIntegrationTest {

    @Autowired private JdbcTemplate jdbc;
    @Autowired private LhAnnouncementDetailSourceReader details;

    @Test
    void canonicalQueryVersionSuppressesOldRows() {
        String query = "PAN_ID=PROJECTION-PAN&CCR_CNNT_SYS_DS_CD=03&UPP_AIS_TP_CD=06&SPL_INF_TP_CD=062";
        String old = query + "&COLLECTION_VERSION=6";
        String current = query + "&COLLECTION_VERSION=7";
        String oldHash = LhAnnouncementQuery.requestHashOf(old);
        String hash = LhAnnouncementQuery.requestHashOf(current);
        UUID record = record("LH_ANNOUNCEMENT_DETAIL", "SUCCESS");
        jdbc.update("INSERT INTO lh_announcement_query_sources(version, source, pan_id, query_hash, request_hash, "
                + "request_description, collected_at, verified_empty, last_collection_record_id) "
                + "VALUES (0, 'LH_ANNOUNCEMENT_DETAIL', 'PROJECTION-PAN', ?, ?, ?, now(), true, ?)",
                LhAnnouncementQuery.requestHashOf(query), hash, current, record);

        assertThat(details.findAllByPanIdAndRequestHashOrderBySourceOrderAsc("PROJECTION-PAN", oldHash)).isEmpty();
    }

    @Test
    void detailProjectionPreservesAllScheduleFieldsAndUnknownActualTime() {
        String query = "PAN_ID=DETAIL-PAN&CCR_CNNT_SYS_DS_CD=03&UPP_AIS_TP_CD=06&SPL_INF_TP_CD=062";
        String description = query + "&COLLECTION_VERSION=6";
        String hash = LhAnnouncementQuery.requestHashOf(description);
        UUID record = record("LH_ANNOUNCEMENT_DETAIL", "IMPORTED");
        long parent = jdbc.queryForObject("INSERT INTO lh_announcement_query_sources(version, source, pan_id, "
                + "query_hash, request_hash, request_description, verified_empty, last_collection_record_id) "
                + "VALUES (0, 'LH_ANNOUNCEMENT_DETAIL', 'DETAIL-PAN', ?, ?, ?, false, ?) RETURNING id", Long.class,
                LhAnnouncementQuery.requestHashOf(query), hash, description, record);
        jdbc.update("INSERT INTO lh_announcement_detail_rows(source_id, source_order, dataset_type, "
                + "application_begin_date, application_end_date, winner_announcement_date) "
                + "VALUES (?, 0, 'SCHEDULE', '20261005', '20261007', '20261009')", parent);

        assertThat(details.findAllByPanIdAndRequestHashOrderBySourceOrderAsc("DETAIL-PAN", hash))
                .singleElement().satisfies(row -> {
                    assertThat(row.getApplicationBeginDate()).isEqualTo("20261005");
                    assertThat(row.getApplicationEndDate()).isEqualTo("20261007");
                    assertThat(row.getWinnerAnnouncementDate()).isEqualTo("20261009");
                    assertThat(row.getCollectedAt()).isNull();
                });
    }

    private UUID record(String source, String status) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO source_collection_records(id, version, source, started_at, finished_at, status, "
                + "stored_row_count) VALUES (?, 0, ?, now(), now(), ?, 0)", id, source, status);
        return id;
    }
}
