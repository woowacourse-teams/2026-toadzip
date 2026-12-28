package com.toadzip.backend.notification.domain;

public record NotificationContent(String type, String targetType, String targetId, String targetName,
        String message, ScheduleReminder schedule) {
    private static final String REGION_TARGET = "REGION";
    private static final String ANNOUNCEMENT_TYPE = "ANNOUNCEMENT_CREATED";
    private static final String ELIGIBLE_TYPE = "ELIGIBLE_ANNOUNCEMENT";
    private static final String COMPLEX_MESSAGE = "관심 단지에 새 공고가 올라왔어요.";
    private static final String INBOX_GUIDE = " 알림 보관함에서 확인해 주세요.";

    public static NotificationContent announcement(String targetType, String targetId, String targetName) {
        String message = COMPLEX_MESSAGE;
        if (isRegionTarget(targetType)) {
            message = regionMessage(targetName);
        }
        return new NotificationContent(ANNOUNCEMENT_TYPE, targetType, targetId, targetName, message, null);
    }

    /** 관심 지역에서 내 조건으로 지원 가능한 공고. */
    public static NotificationContent eligible(String regionCode, String regionName) {
        return new NotificationContent(ELIGIBLE_TYPE, REGION_TARGET, regionCode, regionName,
                eligibleMessage(regionName), null);
    }

    public static NotificationContent reminder(ScheduleReminder schedule) {
        return new NotificationContent("SCHEDULE_REMINDER", "ANNOUNCEMENT", Long.toString(schedule.announcementId()),
                schedule.name(), schedule.message(), schedule);
    }

    /** 보관함이 아는 알림 종류. 지원 가능한 공고 알림도 공고 알림으로 보인다. */
    public String inboxType() {
        if (isEligible()) {
            return ANNOUNCEMENT_TYPE;
        }
        return type;
    }

    private boolean isEligible() {
        return ELIGIBLE_TYPE.equals(type);
    }

    public static boolean isRegionTarget(String targetType) {
        return REGION_TARGET.equals(targetType);
    }

    /** 내용을 알 수 없는 알림의 푸시 본문. */
    public static String defaultPushBody() {
        return COMPLEX_MESSAGE + INBOX_GUIDE;
    }

    public boolean targetsRegion() {
        return isRegionTarget(targetType);
    }

    /** 지역 알림은 한 번에 묶어 보내는 공고 수를 본문에 쓴다. */
    public String pushBody(long announcementCount) {
        return pushMessage(announcementCount) + INBOX_GUIDE;
    }

    private String pushMessage(long announcementCount) {
        if (!targetsRegion()) {
            return message;
        }
        if (isEligible()) {
            return eligiblePushMessage(announcementCount);
        }
        if (announcementCount > 1) {
            return targetName + "에 새 공고 " + announcementCount + "개가 올라왔어요.";
        }
        return regionMessage(targetName);
    }

    private String eligiblePushMessage(long announcementCount) {
        if (announcementCount > 1) {
            return targetName + "에 내 조건에 맞는 공고 " + announcementCount + "개가 있어요.";
        }
        return eligibleMessage(targetName);
    }

    private static String eligibleMessage(String regionName) {
        return regionName + "에 내 조건에 맞는 공고가 있어요.";
    }

    private static String regionMessage(String targetName) {
        return targetName + "에 새 공고가 올라왔어요.";
    }
}
