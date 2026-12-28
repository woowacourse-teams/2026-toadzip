package com.toadzip.backend.ingest.lh.floorplan.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.toadzip.backend.ingest.collection.repository.external.ExternalDataRequestException;
import com.toadzip.backend.ingest.lh.floorplan.domain.LhPageComplex;
import com.toadzip.backend.ingest.lh.floorplan.domain.LhPageComplex.LhPageFloorPlan;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class LhAnnouncementPageParserTest {

    private static final String IMAGES = "https://apply.lh.or.kr/upload/Files/upload_dec/2026/LSE/12/09/";

    private final LhAnnouncementPageParser parser = new LhAnnouncementPageParser(JsonMapper.builder().build());

    @Test
    void 단지_탭마다_소재지와_평면도를_읽는다() {
        String html = page("[[" + plan("46A", "1.jpg", "2.jpg") + "," + plan("55A", "3.PNG", null) + "],[]]",
                tab(0, "과천주암 C2블록", "경기도 과천시 주암동 142") + tab(1, "평면도 없는 단지", ""));

        var complexes = parser.parse(html);

        assertThat(complexes).singleElement().satisfies(complex -> {
            assertThat(complex.name()).isEqualTo("과천주암 C2블록");
            assertThat(complex.address()).isEqualTo("경기도 과천시 주암동 142");
            assertThat(complex.lhComplexNumber()).isEqualTo("C03056");
            assertThat(complex.floorPlans()).containsExactly(
                    new LhPageFloorPlan("46A", null, IMAGES + "1.jpg", IMAGES + "2.jpg"),
                    new LhPageFloorPlan("55A", null, IMAGES + "3.PNG", null));
        });
    }

    @Test
    void 전용면적은_같은_탭의_주택형_안내에서_이름이_같은_줄을_읽는다() {
        String first = tab(0, "첫 단지", "경기도 파주시 독서울1길 39", row("36A", "36.84"));
        String second = tab(1, "둘째 단지", "경기도 파주시 독서울1길 40",
                row("36A 신혼부부", "36.6"), row("26A", "26.54"), row("26A", "26.60"), row("46A", "공고문 확인"));
        String html = page("[[" + plan("36A", "1.jpg", null) + "],[" + plan("36A  신혼부부", "2.jpg", null) + ","
                + plan("26A", "3.jpg", null) + "," + plan("46A", "4.jpg", null) + "," + plan("55A", "5.jpg", null) + "]]",
                first + second);

        assertThat(parser.parse(html)).flatExtracting(LhPageComplex::floorPlans)
                .extracting(LhPageFloorPlan::typeName, LhPageFloorPlan::exclusiveArea)
                .containsExactly(tuple("36A", new BigDecimal("36.84")), tuple("36A 신혼부부", new BigDecimal("36.6")),
                        tuple("26A", null), tuple("46A", null), tuple("55A", null));
    }

    @Test
    void 두_번째_탭의_평면도는_두_번째_탭의_소재지에_붙는다() {
        String html = page("[[],[" + plan("26A", "1.jpg", null) + "]]",
                tab(0, "첫 단지", "경기도 파주시 독서울1길 39") + tab(1, "둘째 단지", "경기도 파주시 독서울1길 40"));

        assertThat(parser.parse(html)).singleElement()
                .satisfies(complex -> assertThat(complex.address()).isEqualTo("경기도 파주시 독서울1길 40"));
    }

    @Test
    void 주석으로_남은_옛_줄은_읽지_않는다() {
        String html = "<script>\n// \tvar wrtancFloorplan = JSON.parse('[[" + plan("99Z", "9.jpg", null) + "]]');\n"
                + "\tvar wrtancFloorplan = JSON.parse('[[]]');\n</script>";

        assertThat(parser.parse(html)).isEmpty();
    }

    @Test
    void 그림이_아닌_첨부는_뺀다() {
        String html = page("[[" + plan("26A", "1.pdf", null) + "," + plan("26B", "2.jpg", "3.pdf") + "]]",
                tab(0, "단지", "경기도 파주시 독서울1길 39"));

        assertThat(parser.parse(html).getFirst().floorPlans())
                .containsExactly(new LhPageFloorPlan("26B", null, IMAGES + "2.jpg", null));
    }

    @Test
    void 형식이_다르면_추정하지_않고_실패한다() {
        String oneTab = tab(0, "단지", "경기도 파주시 독서울1길 39");
        String moved = plan("26A", "1.jpg", null).replace("/Files/upload/", "/other/");

        for (String html : new String[]{
                "<html></html>",
                page("{}", ""),
                page("[[", ""),
                page("[[" + plan("26A", "1.jpg", null) + "]]", ""),
                page("[[" + moved + "]]", oneTab),
                page("[[" + plan("26A", "1.jpg", null).replace("htyNna", "typeName") + "]]", oneTab),
                page("[[" + plan("26A", "1.jpg", null).replace("cmnPhyAhflNm", "fileName") + "]]", oneTab),
                page("[[" + plan("26A", "1.jpg", null) + "]]", oneTab + tab(1, "둘째", "경기도 파주시 독서울1길 40"))}) {
            assertThatThrownBy(() -> parser.parse(html)).isInstanceOf(ExternalDataRequestException.class);
        }
    }

    private static String page(String floorPlans, String tabs) {
        return "<html><body>" + tabs + "<script>\n\tvar wrtancFloorplan = JSON.parse('" + floorPlans
                + "');\n</script></body></html>";
    }

    private static String row(String typeName, String area) {
        return "<tr><td>" + typeName + "</td><td>" + area + "</td><td>575</td><td><a>상세보기</a></td></tr>";
    }

    private static String tab(int index, String name, String address, String... rows) {
        return "<div id=\"wrtancSbdTab" + index + "\"><h4 class=\"tit2 mgt0\">" + name + "</h4><ul>"
                + "<!-- <li class=\"w100\">소재지 : 옛 주소</li> --><li class=\"w100\">소재지 : " + address
                + "</li> <!-- TO-BE --><li>총 세대수 : 575</li></ul><h4 class=\"tit2\">단지 관련 이미지 정보</h4>"
                + "<h4 class=\"tit2\">단지 관련 위치 정보</h4><h4 class=\"tit2\">주택형 안내</h4><table><thead><tr>"
                + "<th>주택형</th><th>전용면적(㎡)</th><th>세대수</th><th>주택형안내</th></tr></thead><tbody>"
                + String.join("", rows) + "</tbody></table></div>";
    }

    private static String plan(String name, String file, String perspective) {
        String perspectiveFields = perspective == null ? ""
                : ",\"persCmnAhflPth\":\"/Files/upload/2026/LSE/12/09/\",\"persCmnPhyAhflNm\":\"" + perspective + "\"";
        return "{\"htyNna\":\"" + name + "\",\"sbdLgoNo\":\"C03056\",\"cmnAhflPth\":\"/Files/upload/2026/LSE/12/09/\","
                + "\"cmnPhyAhflNm\":\"" + file + "\"" + perspectiveFields + "}";
    }
}
