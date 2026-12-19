package com.toadzip.backend.notification.domain;

public record NotificationContent(String type, String targetType, String targetId, String targetName,
        String message, ScheduleReminder schedule) {
    private static final String REGION_TARGET = "REGION";
    private static final String COMPLEX_MESSAGE = "관심 단지에 새 공고가 올라왔어요.";
    private static final String INBOX_GUIDE = " 알림 보관함에서 확인해 주세요.";

    public static NotificationContent announcement(String targetType, String targetId, String targetName) {
        String message = COMPLEX_MESSAGE;
        if (isRegionTarget(targetType)) {
            message = regionMessage(targetName);
        }
        return new NotificationContent("ANNOUNCEMENT_CREATED", targetType, targetId, targetName, message, null);
    }

    public static NotificationContent reminder(ScheduleReminder schedule) {
        return new NotificationContent("SCHEDULE_REMINDER", "ANNOUNCEMENT", Long.toString(schedule.announcementId()),
                schedule.name(), schedule.message(), schedule);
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
        if (announcementCount > 1) {
            return targetName + "에 새 공고 " + announcementCount + "개가 올라왔어요.";
        }
        return regionMessage(targetName);
    }

    private static String regionMessage(String targetName) {
        return targetName + "에 새 공고가 올라왔어요.";
    }
}
