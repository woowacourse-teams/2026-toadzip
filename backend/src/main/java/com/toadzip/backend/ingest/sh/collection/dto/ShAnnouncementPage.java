package com.toadzip.backend.ingest.sh.collection.dto;

import com.toadzip.backend.ingest.collection.board.dto.BoardEntry;
import com.toadzip.backend.ingest.collection.board.dto.BoardPage;
import java.time.LocalDate;
import java.util.List;
import java.util.regex.Pattern;

public record ShAnnouncementPage(int page, int totalCount, List<Entry> entries)
        implements BoardPage<ShAnnouncementPage.Entry> {

    private static final Pattern FOLLOW_UP =
            Pattern.compile("발표|계약\\s*안내|제출\\s*안내|접수\\s*결과|경쟁률|일정\\s*연기");

    public record Entry(String seq, String title, String department, LocalDate registeredDate) implements BoardEntry {

        @Override
        public String key() {
            return seq;
        }

        @Override
        public LocalDate postedDate() {
            return registeredDate;
        }

        /** 주택임대 분류에 함께 올라오는 매입임대·기존주택 전세임대 글. 건설임대가 아니라 받지 않는다. */
        public boolean isPurchaseOrJeonseRental() {
            return title.contains("매입임대") || title.contains("전세임대");
        }

        /** 협동조합 등이 운영하는 사회주택 글. SH가 모집하지 않는다. */
        public boolean isSocialHousing() {
            return title.contains("사회주택");
        }

        /** 이미 모집한 공고의 뒷일(당첨자·심사대상자 발표, 계약·서류 안내, 접수 결과, 경쟁률)을 알리는 글. 원공고 제목을 그대로 품는다. */
        public boolean isFollowUp() {
            return FOLLOW_UP.matcher(title).find();
        }
    }
}
