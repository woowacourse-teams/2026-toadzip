package com.toadzip.backend.ingest.refinement.domain;

import com.toadzip.backend.announcement.domain.AnnouncementPublicationType;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 기관 원천이 공고명에 정정·취소를 표시하는 규칙. 원천 목록에는 정정·취소공고와 원공고를 잇는 값이 없어서, 공고명의 표시로 종류를 정하고
 * 표시를 뗀 이름으로 원공고를 찾는다. 표시는 기관마다 달라 기관 번역기가 이 값을 정하고, 잇는 방법은 기관 공통이다. 목록에 없는 말
 * (`…서류심사대상자 발표` 같은 후속 안내)은 이름의 일부로 남아 정정공고로 보지 않는다.
 *
 * @param markers 정정·취소 표시와 그 표시가 뜻하는 공고 구분. 여러 표시가 있으면 앞에 둔 표시의 구분을 쓴다.
 * @param candidateDays 원공고 후보로 볼 기간. 정정공고 게시일에서 이 일수 전까지의 공고만 후보다. 기간을 두지 않으면 null이다.
 */
public record RevisionRule(List<Marker> markers, Integer candidateDays) {

    private static final Pattern SPACES = Pattern.compile("\\s+");

    public RevisionRule {
        markers = List.copyOf(markers);
        if (candidateDays != null && candidateDays < 0) {
            throw new IllegalArgumentException("원공고 후보 기간은 음수일 수 없습니다.");
        }
    }

    /** 공고명이 정정·취소 표시를 달았으면 그 종류, 아니면 비어 있다. */
    public Optional<AnnouncementPublicationType> publicationType(String name) {
        return markers.stream().filter(marker -> marker.pattern().matcher(name).find()).map(Marker::type)
                .findFirst();
    }

    /** 정정·취소 표시를 모두 떼고 공백을 하나로 맞춘 이름. 정정공고와 후보 공고명에 같은 규칙을 쓴다. */
    public String baseName(String name) {
        String stripped = name;
        boolean removed = true;
        while (removed) {
            removed = false;
            for (Marker marker : markers) {
                Matcher matcher = marker.pattern().matcher(stripped);
                if (matcher.find()) {
                    stripped = stripped.substring(0, matcher.start()) + stripped.substring(matcher.end());
                    removed = true;
                }
            }
        }
        return SPACES.matcher(stripped.strip()).replaceAll(" ");
    }

    /** 원공고 후보의 가장 이른 게시일. 기간을 두지 않으면 null이다. */
    public LocalDate earliestOriginal(LocalDate revisionPostedDate) {
        return candidateDays == null ? null : revisionPostedDate.minusDays(candidateDays);
    }

    /** 공고명에서 찾을 표시 하나. */
    public record Marker(Pattern pattern, AnnouncementPublicationType type) {

        public static Marker correction(String regex) {
            return new Marker(Pattern.compile(regex), AnnouncementPublicationType.CORRECTION);
        }

        public static Marker cancellation(String regex) {
            return new Marker(Pattern.compile(regex), AnnouncementPublicationType.CANCELLATION);
        }
    }
}
