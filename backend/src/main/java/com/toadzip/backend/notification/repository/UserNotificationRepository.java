package com.toadzip.backend.notification.repository;

import com.toadzip.backend.announcement.complex.repository.AnnouncementComplexLinkSql;
import com.toadzip.backend.notification.domain.NotificationContent;
import com.toadzip.backend.notification.domain.NotificationCursor;
import com.toadzip.backend.notification.domain.NotificationRecipient;
import com.toadzip.backend.notification.dto.NotificationPageResponse;
import com.toadzip.backend.notification.dto.NotificationPageResponse.Item;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Repository
@RequiredArgsConstructor
public class UserNotificationRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    @Transactional(propagation = Propagation.MANDATORY)
    public void lockUser(long userId) {
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?,0))", (row, number) -> 0,
                "notification-user:" + userId);
    }

    /**
     * 수신자 페이지의 알림을 한 번에 만든다. 회원별 잠금은 회원 ID 순서로 잡아 교착을 막고,
     * 이미 있는 (회원, 이벤트) 알림은 건드리지 않는다. 새로 만든 알림의 ID만 돌려준다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Long> insertAllIfAbsent(long eventId, long announcementId, String title,
            List<NotificationRecipient> recipients, Instant now) {
        if (recipients.isEmpty()) {
            return List.of();
        }
        Long[] userIds = recipients.stream().map(NotificationRecipient::userId).toArray(Long[]::new);
        String[] contents = recipients.stream()
                .map(recipient -> recipient.content() == null ? null : json.writeValueAsString(recipient.content()))
                .toArray(String[]::new);
        jdbc.query("""
                SELECT count(pg_advisory_xact_lock(hashtextextended('notification-user:' || user_id,0)))
                FROM (SELECT DISTINCT user_id FROM unnest(?::bigint[]) AS u(user_id) ORDER BY user_id) ordered
                """, (row, number) -> 0, (Object) userIds);
        return jdbc.query("""
                INSERT INTO user_notifications(user_id,event_id,announcement_id,title,created_at,expires_at,content)
                SELECT r.user_id,?,?,?,?,?,r.content FROM unnest(?::bigint[],?::text[]) AS r(user_id,content)
                ORDER BY r.user_id
                ON CONFLICT(user_id,event_id) DO NOTHING RETURNING id
                """, (row, number) -> row.getLong(1), eventId, announcementId, title, Timestamp.from(now),
                Timestamp.from(now.plus(Duration.ofDays(90))), userIds, contents);
    }

    public long countUnread(long userId, Instant now) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM user_notifications WHERE user_id=? AND read_at IS NULL AND deleted_at IS NULL AND expires_at>?
                """, Long.class, userId, Timestamp.from(now));
    }

    public NotificationPageResponse findPage(long userId, NotificationCursor cursor, int size, Instant now) {
        var parameters = new MapSqlParameterSource().addValue("user", userId)
                .addValue("now", Timestamp.from(now)).addValue("limit", size + 1);
        String cursorPredicate = "";
        if (cursor != null) {
            cursorPredicate = "WHERE (created_at,id) < (:cursorAt,:cursorId)";
            parameters.addValue("cursorAt", Timestamp.from(cursor.createdAt())).addValue("cursorId", cursor.id());
        }
        List<InboxRow> rows = new NamedParameterJdbcTemplate(jdbc).query("""
                WITH own AS MATERIALIZED (
                    SELECT * FROM user_notifications WHERE user_id=:user AND deleted_at IS NULL AND expires_at>:now
                ), boundary AS (SELECT COALESCE(max(id),0) AS read_through,count(*) AS total_count FROM own),
                page AS (SELECT * FROM own %s ORDER BY created_at DESC,id DESC LIMIT :limit)
                SELECT boundary.read_through,boundary.total_count,page.*,
                    EXISTS(SELECT 1 FROM announcements a WHERE a.id=page.announcement_id AND NOT a.admin_deleted
                            AND a.release_status='PUBLISHED'
                        AND a.status IN ('ORIGINAL','원공고','CORRECTION','정정공고')
                        AND (a.status IN ('ORIGINAL','원공고') OR a.previous_announcement_id IS NOT NULL)
                        AND NOT EXISTS(SELECT 1 FROM announcements successor
                            WHERE successor.previous_announcement_id=a.id AND NOT successor.admin_deleted
                                AND successor.release_status='PUBLISHED')
                        AND EXISTS(SELECT 1 FROM %s link JOIN housing_complexes c ON c.id=link.housing_complex_id
                            WHERE link.announcement_id=a.id AND NOT c.admin_deleted)) AS target_available
                FROM boundary LEFT JOIN page ON true ORDER BY page.created_at DESC,page.id DESC
                """.formatted(cursorPredicate, AnnouncementComplexLinkSql.LINKS), parameters, (row, number) -> {
                    Item item = null;
                    if (row.getObject("id") != null) {
                        Instant readAt = null;
                        if (row.getTimestamp("read_at") != null) {
                            readAt = row.getTimestamp("read_at").toInstant();
                        }
                        NotificationContent content = null;
                        String type = "ANNOUNCEMENT_CREATED";
                        if (row.getString("content") != null) {
                            content = json.readValue(row.getString("content"), NotificationContent.class);
                            type = content.inboxType();
                        }
                        item = new Item(Long.toString(row.getLong("id")), type,
                                Long.toString(row.getLong("announcement_id")), row.getString("title"),
                                row.getTimestamp("created_at").toInstant(), readAt, row.getBoolean("target_available"), content);
                    }
                    return new InboxRow(item, row.getLong("read_through"), row.getLong("total_count"));
                });
        var items = new ArrayList<>(rows.stream().map(InboxRow::item).filter(Objects::nonNull).toList());
        String nextCursor = null;
        if (items.size() > size) {
            items.removeLast();
            Item last = items.getLast();
            nextCursor = new NotificationCursor(last.createdAt(), Long.parseLong(last.id())).encode();
        }
        return new NotificationPageResponse(items, nextCursor, Long.toString(rows.getFirst().readThrough()),
                rows.getFirst().totalCount());
    }

    public boolean markRead(long userId, long id, Instant now) {
        return jdbc.update("""
                UPDATE user_notifications SET read_at=COALESCE(read_at,?) WHERE user_id=? AND id=? AND deleted_at IS NULL AND expires_at>?
                """, Timestamp.from(now), userId, id, Timestamp.from(now)) == 1;
    }

    public Optional<Long> findOwner(long id) {
        return jdbc.query("SELECT user_id FROM user_notifications WHERE id=?", (row, number) -> row.getLong(1), id)
                .stream().findFirst();
    }

    public long maximumId(long userId, Instant now) {
        return jdbc.queryForObject("SELECT COALESCE(max(id),0) FROM user_notifications WHERE user_id=? AND expires_at>?",
                Long.class, userId, Timestamp.from(now));
    }

    public int markThrough(long userId, long bound, Instant now) {
        return jdbc.update("""
                UPDATE user_notifications SET read_at=? WHERE user_id=? AND id<=? AND read_at IS NULL AND deleted_at IS NULL AND expires_at>?
                """, Timestamp.from(now), userId, bound, Timestamp.from(now));
    }

    public long countOwned(long userId, List<Long> ids) {
        if (ids.isEmpty()) {
            return 0;
        }
        return new NamedParameterJdbcTemplate(jdbc).queryForObject(
                "SELECT count(*) FROM user_notifications WHERE user_id=:user AND id IN (:ids)",
                new MapSqlParameterSource().addValue("user", userId).addValue("ids", ids), Long.class);
    }

    public void deleteSelected(long userId, List<Long> ids, Instant now) {
        new NamedParameterJdbcTemplate(jdbc).update("""
                UPDATE user_notifications SET deleted_at=:now
                WHERE user_id=:user AND id IN (:ids) AND deleted_at IS NULL
                """, new MapSqlParameterSource().addValue("user", userId).addValue("ids", ids)
                .addValue("now", Timestamp.from(now)));
    }

    public void deleteThrough(long userId, long bound, List<Long> excluded, Instant now) {
        var parameters = new MapSqlParameterSource().addValue("user", userId).addValue("bound", bound)
                .addValue("now", Timestamp.from(now));
        String exclusion = "";
        if (!excluded.isEmpty()) {
            exclusion = " AND id NOT IN (:excluded)";
            parameters.addValue("excluded", excluded);
        }
        new NamedParameterJdbcTemplate(jdbc).update("""
                UPDATE user_notifications SET deleted_at=:now
                WHERE user_id=:user AND id<=:bound AND deleted_at IS NULL
                """ + exclusion, parameters);
    }

    private record InboxRow(Item item, long readThrough, long totalCount) {
    }
}
