package com.toadzip.backend.announcement.service;

import com.toadzip.backend.announcement.complex.domain.AnnouncementHousingComplex;
import com.toadzip.backend.announcement.complex.repository.AnnouncementHousingComplexRepository;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementPublished;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * 공급표를 확정한 공고를 공개하고 알림이 듣는 사건을 낸다. 공고문 보정과 주택목록 저장이 함께 쓴다. 부르는 쪽의 트랜잭션에서 쓰며, 저장한 결과로
 * 공개 조건을 다시 확인해 맞지 않으면 그 저장까지 함께 거절한다.
 */
@Component
@RequiredArgsConstructor
public class AnnouncementPublishing {

    private final AnnouncementHousingComplexRepository links;
    private final ApplicationEventPublisher events;

    /** 이미 공개한 공고면 아무것도 하지 않는다. */
    public void publish(Announcement announcement) {
        var linked = links.findAllByAnnouncementId(announcement.getId()).stream()
                .map(AnnouncementHousingComplex::getHousingComplex).toList();
        if (announcement.publish(linked)) {
            events.publishEvent(new AnnouncementPublished(announcement));
        }
    }
}
