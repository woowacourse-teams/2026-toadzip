package com.toadzip.backend.writeownership.repository;

import com.toadzip.backend.writeownership.exception.WriteOwnershipLostException;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class WriteOwnershipRepository {

    private final JdbcTemplate jdbcTemplate;

    public WriteOwnershipRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void lockAndVerify(UUID ownerId, long generation) {
        Boolean owns = jdbcTemplate.query("""
                SELECT owner_id, generation FROM ingest_execution_ownership WHERE id = 1 FOR SHARE
                """, result -> result.next()
                        && ownerId.equals(result.getObject("owner_id", UUID.class))
                        && generation == result.getLong("generation"));
        if (!Boolean.TRUE.equals(owns)) {
            throw new WriteOwnershipLostException();
        }
    }
}
