package com.toadzip.backend.announcement.result.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.toadzip.backend.announcement.result.domain.Cutline;
import com.toadzip.backend.announcement.result.domain.PurchasedRentalProgram;
import com.toadzip.backend.announcement.result.domain.RecruitmentPlace;
import com.toadzip.backend.announcement.result.domain.RecruitmentResult;
import com.toadzip.backend.announcement.result.domain.RecruitmentRound;
import java.time.LocalDate;
import java.util.List;

/**
 * 이 공고와 같은 유형으로 모집했던 지난 결과. 견줄 결과가 없으면 units와 districts가 비어 있다.
 *
 * @param program 결과를 공개하지 않는 유형의 공고면 null이다
 * @param dataDate 기관 자료의 기준일. 견줄 결과가 없으면 null이다
 * @param units 이 공고에서 신청할 곳마다 이름이 같은 곳의 지난 회차(최근부터). 처음 모집하는 곳이면 rounds가 비어 있다
 * @param districts 신청할 곳이 있는 시·군·구마다 최근 회차
 */
public record PastResultsResponse(PurchasedRentalProgram program, LocalDate dataDate, String sourceUrl,
        List<Unit> units, List<District> districts) {

    private static final String SOURCE_URL = "https://www.data.go.kr/data/15179716/fileData.do";

    public PastResultsResponse {
        units = List.copyOf(units);
        districts = List.copyOf(districts);
    }

    public static PastResultsResponse empty(PurchasedRentalProgram program) {
        return new PastResultsResponse(program, null, SOURCE_URL, List.of(), List.of());
    }

    public static PastResultsResponse of(PurchasedRentalProgram program, LocalDate dataDate, List<Unit> units,
            List<District> districts) {
        return new PastResultsResponse(program, dataDate, SOURCE_URL, units, districts);
    }

    /** 신청할 곳 하나. unitName은 공고 응답의 sourceComplexName과 같고, districtName은 districts의 name이다. */
    public record Unit(String unitName, String districtName, List<Round> rounds) {

        public static Unit of(String unitName, RecruitmentPlace place, List<RecruitmentRound> rounds) {
            return new Unit(unitName, place.name(), rounds.stream().map(Round::from).toList());
        }
    }

    public record District(String name, List<Round> rounds) {

        public static District of(RecruitmentPlace place, List<RecruitmentRound> rounds) {
            return new District(place.name(), rounds.stream().map(Round::from).toList());
        }
    }

    /** 같은 날 공고한 모집을 합친 것. results는 신청할 곳이나 면적마다의 결과다. */
    public record Round(LocalDate announcementDate, int recruitCount, int applicantCount, List<Result> results) {

        static Round from(RecruitmentRound round) {
            return new Round(round.announcementDate(), round.recruitCount(), round.applicantCount(),
                    round.results().stream().map(Result::from).toList());
        }
    }

    /** 당첨자나 예비입주자를 뽑지 않았거나 뽑힌 사람이 없으면 그 커트라인이 없다. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Result(String unitName, LocalDate announcementDate, LocalDate resultDate, int recruitCount,
            int applicantCount, CutlineResponse winner, CutlineResponse waitlist) {

        static Result from(RecruitmentResult result) {
            return new Result(result.unitName(), result.announcementDate(), result.resultDate(), result.recruitCount(),
                    result.applicantCount(), CutlineResponse.from(result.winner()),
                    CutlineResponse.from(result.waitlist()));
        }
    }

    /** 점수로 가르지 않은 순위면 score가 없다. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CutlineResponse(String rank, Integer score) {

        static CutlineResponse from(Cutline cutline) {
            if (cutline == null) {
                return null;
            }
            return new CutlineResponse(cutline.rank(), cutline.score());
        }
    }
}
