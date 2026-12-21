package com.toadzip.backend.ingest.lh.revision.service;

import static com.toadzip.backend.TestInstants.FIXED_NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementFixture;
import com.toadzip.backend.announcement.domain.AnnouncementPublicationType;
import com.toadzip.backend.announcement.exception.InvalidAnnouncementRequestException;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.datachange.exception.AdminDataInvalidException;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.ingest.lh.revision.dto.VerifiedLhRevisionRequest;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * 정정공고 확인이 거절하는 경우를 지킨다. 첫 테스트의 이어지는 요청에서 한 가지만 바꿔, 거절이 그 한 가지 때문임을 보인다. 실제 저장과
 * 휴지통 응답은 VerifiedAnnouncementScheduleIntegrationTest가 지킨다.
 */
class VerifiedLhRevisionServiceTest {

    private static final String FIRST_PAN = "2015122300020681";
    private static final String SECOND_PAN = "2015122300020856";
    private static final String THIRD_PAN = "2015122300020999";
    private static final String EVIDENCE_URL = "https://apply.lh.or.kr/lhapply/lhFile.do?fileid=68429633";

    private final AnnouncementRepository repository = mock(AnnouncementRepository.class);
    private final VerifiedLhRevisionService service = new VerifiedLhRevisionService(repository);

    @Test
    void 공식_근거로_확인한_정정공고를_이전_공고에_잇는다() {
        Announcement previous = stored(1L, lhAnnouncement(FIRST_PAN));
        Announcement correction = stored(2L, lhAnnouncement(SECOND_PAN));

        service.link(2L, request(1L, FIRST_PAN, SECOND_PAN));

        assertThat(correction.getPreviousAnnouncement()).isSameAs(previous);
        assertThat(correction.getStatus()).isEqualTo(AnnouncementPublicationType.CORRECTION);
        assertThat(correction.getRevisionEvidenceUrl()).isEqualTo(EVIDENCE_URL);
    }

    @Test
    void 취소공고는_정정공고로도_이전_공고로도_잇지_않는다() {
        Announcement original = stored(1L, lhAnnouncement(FIRST_PAN));
        Announcement cancellation = stored(2L, lhAnnouncement(SECOND_PAN)
                .revisionOf(original, "LH:" + FIRST_PAN, AnnouncementPublicationType.CANCELLATION));
        Announcement correction = stored(3L, lhAnnouncement(THIRD_PAN));

        assertRejected(2L, request(1L, FIRST_PAN, SECOND_PAN));
        assertRejected(3L, request(2L, SECOND_PAN, THIRD_PAN));

        assertThat(cancellation.getStatus()).isEqualTo(AnnouncementPublicationType.CANCELLATION);
        assertThat(cancellation.getRevisionEvidenceUrl()).isNull();
        assertNotLinked(correction);
    }

    @Test
    void 여러_공고를_거쳐_자기로_이어지는_공고는_이전_공고로_잇지_않는다() {
        Announcement first = stored(1L, lhAnnouncement(FIRST_PAN));
        Announcement second = stored(2L, lhAnnouncement(SECOND_PAN)
                .revisionOf(first, "LH:" + FIRST_PAN, AnnouncementPublicationType.CORRECTION));
        stored(3L, lhAnnouncement(THIRD_PAN)
                .revisionOf(second, "LH:" + SECOND_PAN, AnnouncementPublicationType.CORRECTION));

        assertRejected(1L, request(3L, THIRD_PAN, FIRST_PAN));

        assertNotLinked(first);
    }

    @Test
    void 다른_이전_공고에_이어진_정정공고는_다른_공고로_다시_잇지_않는다() {
        Announcement linkedPrevious = stored(1L, lhAnnouncement(FIRST_PAN));
        Announcement correction = stored(2L, lhAnnouncement(SECOND_PAN)
                .revisionOf(linkedPrevious, "LH:" + FIRST_PAN, AnnouncementPublicationType.CORRECTION));
        stored(3L, lhAnnouncement(THIRD_PAN));

        assertRejected(2L, request(3L, THIRD_PAN, SECOND_PAN));

        assertThat(correction.getPreviousAnnouncement()).isSameAs(linkedPrevious);
        assertThat(correction.getRevisionEvidenceUrl()).isNull();
    }

    @Test
    void 다른_공고가_이미_정정한_공고에는_잇지_않는다() {
        Announcement previous = stored(1L, lhAnnouncement(FIRST_PAN));
        Announcement correction = stored(2L, lhAnnouncement(SECOND_PAN));
        when(repository.existsByPreviousAnnouncementAndIdNot(previous, 2L)).thenReturn(true);

        assertRejected(2L, request(1L, FIRST_PAN, SECOND_PAN));

        assertNotLinked(correction);
    }

    @Test
    void 휴지통에_있는_취소공고는_휴지통_오류가_아니라_요청_오류로_거절한다() {
        Announcement original = stored(1L, lhAnnouncement(FIRST_PAN));
        Announcement trashedCancellation = stored(2L, lhAnnouncement(SECOND_PAN)
                .revisionOf(original, "LH:" + FIRST_PAN, AnnouncementPublicationType.CANCELLATION));
        trashedCancellation.moveToTrash(FIXED_NOW);

        assertRejected(2L, request(1L, FIRST_PAN, SECOND_PAN));
    }

    @Test
    void 같은_공고끼리나_같은_원천_번호로는_잇지_않는다() {
        stored(1L, lhAnnouncement(FIRST_PAN));
        Announcement correction = stored(2L, lhAnnouncement(FIRST_PAN));

        // LH 원천 번호와 근거는 서비스가, 이을 수 있는 두 공고인지는 공고가 확인한다.
        assertThatThrownBy(() -> service.link(2L, request(2L, FIRST_PAN, FIRST_PAN)))
                .isExactlyInstanceOf(AdminDataInvalidException.class).hasMessage("정정 공고 연결과 공식 근거가 필요합니다.");
        assertThatThrownBy(() -> service.link(2L, request(1L, FIRST_PAN, FIRST_PAN)))
                .isExactlyInstanceOf(AdminDataInvalidException.class).hasMessage("정정 공고 연결과 공식 근거가 필요합니다.");

        assertNotLinked(correction);
    }

    @Test
    void 요청한_원천_번호가_공고가_따르는_LH_공고와_다르면_잇지_않는다() {
        stored(1L, lhAnnouncement(FIRST_PAN));
        Announcement correction = stored(2L, lhAnnouncement(SECOND_PAN));

        assertRejected(2L, request(1L, THIRD_PAN, SECOND_PAN));
        assertRejected(2L, request(1L, FIRST_PAN, THIRD_PAN));

        assertNotLinked(correction);
    }

    @Test
    void LH_공고가_아니면_정정공고로도_이전_공고로도_잇지_않는다() {
        stored(1L, lhAnnouncement(FIRST_PAN));
        Announcement otherAgency = stored(2L, lhAnnouncement(SECOND_PAN).provider(AgencyCode.GH));
        Announcement correction = stored(3L, lhAnnouncement(THIRD_PAN));

        assertRejected(2L, request(1L, FIRST_PAN, SECOND_PAN));
        assertRejected(3L, request(2L, SECOND_PAN, THIRD_PAN));

        assertNotLinked(otherAgency);
        assertNotLinked(correction);
    }

    @Test
    void 공식_LH_주소가_아닌_근거로는_잇지_않는다() {
        stored(1L, lhAnnouncement(FIRST_PAN));
        Announcement correction = stored(2L, lhAnnouncement(SECOND_PAN));

        assertRejected(2L, new VerifiedLhRevisionRequest(1L, FIRST_PAN, SECOND_PAN,
                "https://lh.or.kr.example.com/notice.pdf", "공식 정정 확인"));

        assertNotLinked(correction);
    }

    private void assertRejected(long correctionId, VerifiedLhRevisionRequest request) {
        assertThatThrownBy(() -> service.link(correctionId, request))
                .isInstanceOf(InvalidAnnouncementRequestException.class);
    }

    private static void assertNotLinked(Announcement announcement) {
        assertThat(announcement.getPreviousAnnouncement()).isNull();
        assertThat(announcement.getStatus()).isEqualTo(AnnouncementPublicationType.ORIGINAL);
        assertThat(announcement.getRevisionEvidenceUrl()).isNull();
    }

    private Announcement stored(long id, AnnouncementFixture fixture) {
        Announcement announcement = fixture.build();
        ReflectionTestUtils.setField(announcement, "id", id);
        when(repository.findByIdForUpdate(id)).thenReturn(Optional.of(announcement));
        when(repository.findById(id)).thenReturn(Optional.of(announcement));
        return announcement;
    }

    private static AnnouncementFixture lhAnnouncement(String panId) {
        return AnnouncementFixture.announcement().provider(AgencyCode.LH).sourceAnnouncementIdentifier("LH:" + panId);
    }

    private static VerifiedLhRevisionRequest request(long previousId, String previousPanId, String correctedPanId) {
        return new VerifiedLhRevisionRequest(previousId, previousPanId, correctedPanId, EVIDENCE_URL, "공식 정정 확인");
    }
}
