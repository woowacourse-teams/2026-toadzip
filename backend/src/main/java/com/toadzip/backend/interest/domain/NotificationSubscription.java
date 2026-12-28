package com.toadzip.backend.interest.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import org.hibernate.annotations.ColumnDefault;

@Entity
@Table(name = "notification_subscriptions", uniqueConstraints = @UniqueConstraint(name = "uk_notification_subscription_target",
        columnNames = {"user_id", "target_type", "target_id"}))
public class NotificationSubscription {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private NotificationTargetType targetType;

    @Column(nullable = false, length = 19)
    private String targetId;

    @Column(nullable = false)
    private boolean active;

    /** 관심 지역에서 내 조건에 맞는 공고만 받는다. */
    @Column(nullable = false)
    @ColumnDefault("false")
    private boolean eligibleOnly;

    @Column(nullable = false)
    private Instant updatedAt;

    @Column(nullable = false)
    @ColumnDefault("CURRENT_TIMESTAMP")
    private Instant activatedAt;

    @Column(nullable = false)
    private Instant expiresAt;

    protected NotificationSubscription() {
    }
}
