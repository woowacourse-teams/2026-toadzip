package com.toadzip.backend.ingest.lh.floorplan.repository;

import com.toadzip.backend.ingest.collection.repository.external.ExternalDataRequestException;
import com.toadzip.backend.ingest.lh.floorplan.domain.LhPageComplex;
import com.toadzip.backend.ingest.lh.floorplan.domain.LhPageComplex.LhPageFloorPlan;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * LH청약플러스 공고 페이지에서 단지 탭마다 평면도를 읽는다. 평면도는 화면 스크립트의 `wrtancFloorplan` 배열에 탭 순서대로 있고, 단지 이름과
 * 소재지는 같은 순서의 `wrtancSbdTab{n}` 탭에 있다. 전용면적은 그 탭의 주택형 안내 표에서 이름이 같은 줄에 적혀 있다. 형식이 다르면
 * 추정하지 않고 실패로 둔다.
 */
@Component
public class LhAnnouncementPageParser {

    // 같은 줄이 주석(//)으로 한 번 더 있어, var로 시작하는 줄만 읽는다.
    private static final Pattern FLOOR_PLANS =
            Pattern.compile("(?m)^[\\t ]*var\\s+wrtancFloorplan\\s*=\\s*JSON\\.parse\\('(.*)'\\)");
    private static final Pattern UPLOAD_DIRECTORY = Pattern.compile("/Files/upload/[0-9A-Za-z/_-]+/");
    private static final Pattern IMAGE_NAME = Pattern.compile("(?i)[0-9A-Za-z_.-]+\\.(?:jpg|jpeg|png|gif|bmp)");
    private static final String IMAGE_ROOT = "https://apply.lh.or.kr/upload/Files/upload_dec/";
    private static final String ADDRESS_LABEL = "소재지 :";
    private static final String TYPE_NAME_HEADER = "주택형";
    private static final String AREA_HEADER = "전용면적(㎡)";
    private static final Pattern AREA = Pattern.compile("\\d{1,3}(?:\\.\\d+)?");

    private final ObjectMapper mapper;

    public LhAnnouncementPageParser(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    /** 평면도가 있는 단지 탭. 평면도를 올리지 않은 공고면 비어 있다. */
    public List<LhPageComplex> parse(String html) {
        JsonNode tabs = floorPlanTabs(html);
        Document page = Jsoup.parse(html);
        requireSameOrder(tabs, page);
        List<LhPageComplex> complexes = new ArrayList<>();
        for (int index = 0; index < tabs.size(); index++) {
            List<LhPageFloorPlan> plans = floorPlans(tabs.get(index), areasByTypeName(page, index));
            if (!plans.isEmpty()) {
                complexes.add(complex(page, index, tabs.get(index), plans));
            }
        }
        return complexes;
    }

    /** 평면도와 단지는 순서로만 이어진다. 수가 다르면 어느 단지의 평면도인지 알 수 없다. */
    private static void requireSameOrder(JsonNode tabs, Document page) {
        boolean hasFloorPlan = tabs.valueStream().anyMatch(tab -> !tab.isEmpty());
        if (hasFloorPlan && tabs.size() != page.select("[id~=^wrtancSbdTab\\d+$]").size()) {
            throw new ExternalDataRequestException("LH 공고 페이지의 평면도 묶음과 단지 탭 수가 다릅니다.");
        }
    }

    private JsonNode floorPlanTabs(String html) {
        Matcher matcher = FLOOR_PLANS.matcher(html);
        if (!matcher.find()) {
            throw new ExternalDataRequestException("LH 공고 페이지에 평면도 목록이 없습니다.");
        }
        try {
            JsonNode tabs = mapper.readTree(matcher.group(1).replace("\\'", "'"));
            if (tabs.isArray()) {
                return tabs;
            }
        }
        catch (JacksonException exception) {
            throw new ExternalDataRequestException("LH 공고 페이지의 평면도 목록을 읽지 못했습니다.", exception);
        }
        throw new ExternalDataRequestException("LH 공고 페이지의 평면도 목록이 배열이 아닙니다.");
    }

    /** 이름 하나에 면적이 둘 이상 적혔으면 어느 것인지 알 수 없어 뺀다. */
    private static Map<String, BigDecimal> areasByTypeName(Document page, int index) {
        Map<String, Set<BigDecimal>> written = new HashMap<>();
        for (Element table : page.select("#wrtancSbdTab" + index + " table")) {
            List<String> headers = table.select("thead th").eachText();
            int nameColumn = headers.indexOf(TYPE_NAME_HEADER);
            int areaColumn = headers.indexOf(AREA_HEADER);
            if (nameColumn < 0 || areaColumn < 0) {
                continue;
            }
            for (Element row : table.select("tbody tr")) {
                Elements cells = row.children();
                if (cells.size() == headers.size() && AREA.matcher(cells.get(areaColumn).text()).matches()) {
                    written.computeIfAbsent(spaced(cells.get(nameColumn).text()), ignored -> new HashSet<>())
                            .add(new BigDecimal(cells.get(areaColumn).text()).stripTrailingZeros());
                }
            }
        }
        Map<String, BigDecimal> areas = new HashMap<>();
        written.forEach((name, values) -> {
            if (values.size() == 1) {
                areas.put(name, values.iterator().next());
            }
        });
        return areas;
    }

    private static String spaced(String name) {
        return name.strip().replaceAll("\\s+", " ");
    }

    private List<LhPageFloorPlan> floorPlans(JsonNode tab, Map<String, BigDecimal> areas) {
        List<LhPageFloorPlan> plans = new ArrayList<>();
        for (JsonNode item : tab) {
            requireFields(item);
            String name = spaced(item.path("htyNna").asString(""));
            Optional<String> plan = imageUrl(item, "cmnAhflPth", "cmnPhyAhflNm");
            if (!name.isEmpty() && plan.isPresent()) {
                plans.add(new LhPageFloorPlan(name, areas.get(name), plan.get(),
                        imageUrl(item, "persCmnAhflPth", "persCmnPhyAhflNm").orElse(null)));
            }
        }
        return plans;
    }

    /** 필드가 사라지면 평면도를 내린 것이 아니라 화면 형식이 바뀐 것이다. 비운 값과 구분해야 받은 평면도를 지우지 않는다. */
    private static void requireFields(JsonNode item) {
        if (!item.has("htyNna") || !item.has("cmnAhflPth") || !item.has("cmnPhyAhflNm")) {
            throw new ExternalDataRequestException("LH 평면도 항목의 형식이 다릅니다.");
        }
    }

    /** 그림이 아닌 첨부(pdf)는 비어 있다. */
    private Optional<String> imageUrl(JsonNode item, String directoryField, String nameField) {
        String directory = item.path(directoryField).asString("");
        String name = item.path(nameField).asString("");
        if (directory.isEmpty() || !IMAGE_NAME.matcher(name).matches()) {
            return Optional.empty();
        }
        if (!UPLOAD_DIRECTORY.matcher(directory).matches()) {
            throw new ExternalDataRequestException("LH 평면도 그림 경로 형식이 다릅니다.");
        }
        return Optional.of(IMAGE_ROOT + directory.substring("/Files/upload/".length()) + name);
    }

    private LhPageComplex complex(Document page, int index, JsonNode tab, List<LhPageFloorPlan> plans) {
        Elements section = page.select("#wrtancSbdTab" + index);
        String address = section.select("li").stream().map(Element::text)
                .filter(text -> text.startsWith(ADDRESS_LABEL))
                .map(text -> text.substring(ADDRESS_LABEL.length()).strip())
                .filter(text -> !text.isEmpty()).findFirst()
                .orElseThrow(() -> new ExternalDataRequestException("LH 평면도의 단지 소재지를 찾지 못했습니다."));
        // 탭의 첫 제목이 단지 이름이고, 그 아래로 '주택형 안내' 같은 소제목이 이어진다.
        String name = section.select("h4").stream().findFirst().map(Element::text).orElse("");
        return new LhPageComplex(name, address, tab.get(0).path("sbdLgoNo").asString(""), plans);
    }
}
