package com.toadzip.backend.ingest.refinement.domain;

import com.toadzip.backend.announcement.domain.AnnouncementPublicationType;
import java.util.Optional;

/**
 * 기관별 정정공고 표기 규칙. 원천 목록에는 정정·취소공고와 원공고를 잇는 값이 없어서, 공고명의 기관별 표시로 종류를 정하고 표시를 뗀
 * 이름으로 원공고를 찾는다. LH는 머리말로 정정과 취소를 나누고, SH·GH 게시판은 정정만 표시한다.
 */
public enum RevisionRule {
    LH {
        @Override
        public Optional<AnnouncementPublicationType> publicationType(String name) {
            return new LhRevisionName(name).publicationType();
        }

        @Override
        public String baseName(String name) {
            return new LhRevisionName(name).baseName();
        }
    },
    SH {
        @Override
        public Optional<AnnouncementPublicationType> publicationType(String name) {
            return correction(BoardRevisionName.sh(name));
        }

        @Override
        public String baseName(String name) {
            return BoardRevisionName.sh(name).baseName();
        }
    },
    GH {
        @Override
        public Optional<AnnouncementPublicationType> publicationType(String name) {
            return correction(BoardRevisionName.gh(name));
        }

        @Override
        public String baseName(String name) {
            return BoardRevisionName.gh(name).baseName();
        }
    };

    /** 공고명이 정정·취소 표시를 달았으면 그 종류, 아니면 비어 있다. */
    public abstract Optional<AnnouncementPublicationType> publicationType(String name);

    /** 정정 표시를 모두 떼고 공백을 하나로 맞춘 이름. 정정공고와 후보 공고명에 같은 규칙을 쓴다. */
    public abstract String baseName(String name);

    private static Optional<AnnouncementPublicationType> correction(BoardRevisionName name) {
        return name.isRevision() ? Optional.of(AnnouncementPublicationType.CORRECTION) : Optional.empty();
    }
}
