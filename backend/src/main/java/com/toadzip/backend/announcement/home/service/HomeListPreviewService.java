package com.toadzip.backend.announcement.home.service;

import com.toadzip.backend.announcement.attachment.service.AnnouncementAttachmentService;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.exception.AnnouncementNotFoundException;
import com.toadzip.backend.announcement.home.dto.AgencyHomeSupply;
import com.toadzip.backend.announcement.home.dto.HomeList;
import com.toadzip.backend.announcement.home.dto.HomeListPreview;
import com.toadzip.backend.announcement.home.dto.HomeListPreview.GroupMatch;
import com.toadzip.backend.announcement.home.dto.SavedReserve;
import com.toadzip.backend.announcement.home.repository.RecruitedHomeRepository;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 공고의 주택목록 엑셀을 읽어, 관리자가 저장 전에 확인할 값으로 돌려준다. 아무것도 저장하지 않는다. 첨부와 기관의 공급 규모를 밖에서 받아오므로
 * 기다리는 동안 DB 연결을 쥐지 않게 트랜잭션을 열지 않는다.
 */
@Service
@RequiredArgsConstructor
public class HomeListPreviewService {

    private final AnnouncementRepository announcements;
    private final AnnouncementAttachmentService attachments;
    private final HomeListReader reader;
    private final PurchasedBuildings buildings;
    private final AgencyHomeSupplies agencySupplies;
    private final RecruitedHomeRepository homes;

    /** 수집이 받아 둔 첨부로 읽는다. */
    public HomeListPreview collected(long announcementId, long attachmentId) {
        return preview(announcementId, attachments.readHomeList(announcementId, attachmentId));
    }

    /** 관리자가 올린 파일로 읽는다. */
    public HomeListPreview uploaded(long announcementId, byte[] file) {
        return preview(announcementId, file);
    }

    private HomeListPreview preview(long announcementId, byte[] file) {
        Announcement announcement = announcements.findById(announcementId).orElseThrow(AnnouncementNotFoundException::new);
        announcement.requireOutOfTrash();
        HomeList list = reader.read(file);
        Optional<AgencyHomeSupply> agency = agencySupplies.find(announcement.sourceKey());
        List<SavedReserve> saved = homes.findReservesByAnnouncementId(announcementId);
        return new HomeListPreview(announcement.getVersion(), list,
                buildings.match(list.buildings().stream().map(HomeList.Building::address).toList()),
                list.groups().stream().map(group -> match(list, group, agency, saved)).toList(),
                agency.map(AgencyHomeSupply::homeCount).orElse(null));
    }

    private static GroupMatch match(HomeList list, String group, Optional<AgencyHomeSupply> agency, List<SavedReserve> saved) {
        int homes = (int) list.homes().stream().filter(home -> group.equals(home.group())).count();
        List<AgencyHomeSupply.Group> named = agency.stream().flatMap(supply -> supply.groups().stream())
                .filter(candidate -> sameName(candidate.name(), group)).toList();
        // 기관은 여성전용처럼 신청 자격이 갈리는 주택군을 같은 이름의 여러 줄로 나눠 준다.
        Integer known = total(named, AgencyHomeSupply.Group::homeCount);
        boolean same = known != null && known == homes;
        return new GroupMatch(homes, known, same ? total(named, AgencyHomeSupply.Group::reserveCount) : null,
                saved.stream().filter(reserve -> sameName(reserve.groupName(), group)).map(SavedReserve::count).findFirst().orElse(null));
    }

    /** 하나라도 모르면 합을 알 수 없다. */
    private static Integer total(List<AgencyHomeSupply.Group> groups, Function<AgencyHomeSupply.Group, Integer> count) {
        List<Integer> counts = groups.stream().map(count).toList();
        return counts.isEmpty() || counts.contains(null) ? null : counts.stream().mapToInt(Integer::intValue).sum();
    }

    /** 기관은 같은 주택군을 `전북 전주시(덕진구)`와 `전북전주시(덕진구)`처럼 띄어쓰기만 다르게 적는다. */
    private static boolean sameName(String one, String other) {
        return compact(one).equals(compact(other));
    }

    private static String compact(String name) {
        return name.replaceAll("[\\s\\u00A0]+", "");
    }
}
