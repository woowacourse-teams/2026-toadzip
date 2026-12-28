package com.toadzip.backend.ingest.collection.domain;

public enum ExternalDataSource {
    MYHOME_COMPLEX("myhome-complex"),
    MYHOME_ANNOUNCEMENT("myhome-announcement"),
    LH_LEASE_CATALOG("lh-lease-catalog"),
    LH_ANNOUNCEMENT_CATALOG("lh-announcement-catalog"),
    LH_ANNOUNCEMENT_DETAIL("lh-announcement-detail"),
    LH_ANNOUNCEMENT_SUPPLY("lh-announcement-supply"),
    SH_ANNOUNCEMENT("sh-announcement"),
    GH_ANNOUNCEMENT("gh-announcement"),
    LH_ANNOUNCEMENT_PAGE("lh-announcement-page"),
    LH_RECRUITMENT_RESULT("lh-recruitment-result"),
    KAPT_COMPLEX("kapt-complex"),
    KAPT_MAINTENANCE_FEE("kapt-maintenance-fee");

    private final String operation;

    ExternalDataSource(String operation) {
        this.operation = operation;
    }

    public String operation() {
        return operation;
    }
}
