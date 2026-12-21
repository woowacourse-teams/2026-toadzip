package com.toadzip.backend.announcement.domain;

/**
 * 공고의 수명주기다. 기관 원천으로 들어온 공고는 모두 미확정으로 시작하고, 관리자 보정이나 공고문(PDF) 확정을 거쳐 확정되며, 공개는 곧 확정이다.
 * 상태가 사용자에게 보일지, 보정·공개 뒤 어느 상태가 될지를 답하고, 기관 원천을 만나면 원천을 따를지 원천 검토로 알릴지 스스로 한다
 * ({@link #meetSource}). 휴지통은 상태가 아니라 이 위에 덮는 표시라 복원하면 이 상태로 돌아온다.
 */
public enum AnnouncementLifecycle {

    /** 원천이 값을 정하고 사용자에게 보이지 않는다. */
    UNCONFIRMED {
        @Override
        public boolean isPublic() {
            return false;
        }

        @Override
        public boolean meetSource(SourceChange change) {
            return change.follow();
        }

        @Override
        AnnouncementLifecycle confirmed() {
            return CONFIRMED_PENDING;
        }

        @Override
        AnnouncementLifecycle published() {
            return CONFIRMED;
        }
    },

    /** 사람이 값을 정했지만 아직 공개하지 않았다. 원천은 덮지 않고 다르면 원천 검토로 알린다. */
    CONFIRMED_PENDING {
        @Override
        public boolean isPublic() {
            return false;
        }

        @Override
        AnnouncementLifecycle confirmed() {
            return this;
        }

        @Override
        AnnouncementLifecycle published() {
            return CONFIRMED;
        }
    },

    /** 사람이 확정해 공개했다. 원천은 덮지 않고 다르면 원천 검토로 알린다. */
    CONFIRMED {
        @Override
        public boolean isPublic() {
            return true;
        }

        @Override
        AnnouncementLifecycle confirmed() {
            return this;
        }

        @Override
        AnnouncementLifecycle published() {
            return this;
        }
    };

    /** 사용자에게 보이는 공고다. */
    public abstract boolean isPublic();

    /**
     * 기관 원천을 만났을 때 이 상태가 하는 일. 원천을 따르는 상태(미확정)는 원천 값을 따르고, 따르지 않는 상태(확정 대기·확정)는 바꾸지
     * 않고 원천이 알려 준 값이 지금 값과 다르면 원천 검토로 알린다. 값을 바꿨으면 true다.
     */
    public boolean meetSource(SourceChange change) {
        if (change.differs()) {
            change.requireReview();
        }
        return false;
    }

    /** 관리자 보정이나 공고 공급표(정본) 확정 뒤의 상태. */
    abstract AnnouncementLifecycle confirmed();

    /** 공개한 뒤의 상태. */
    abstract AnnouncementLifecycle published();

    /** 상태가 기관 원천을 만났을 때 고르는 반응. 원천 값(공고 칸이나 공고에 딸린 행)마다 하나씩 만든다. */
    public interface SourceChange {

        /** 원천이 알려 준 값이 지금 값과 다른지. 원천이 모르는 값은 다르다고 보지 않는다. */
        boolean differs();

        /** 원천 값을 따른다. 바꿨으면 true다. */
        boolean follow();

        /** 원천 값을 따르지 않고 원천 검토로 알린다. */
        void requireReview();
    }

    /** 저장소가 계산해 두는 공개 상태(`release_status`)와 같은 값이다. */
    public AnnouncementReleaseStatus releaseStatus() {
        return isPublic() ? AnnouncementReleaseStatus.PUBLISHED : AnnouncementReleaseStatus.UNCONFIRMED;
    }
}
