package com.toadzip.backend.housing.service;

import com.toadzip.backend.datachange.domain.AdminDataChange;
import com.toadzip.backend.datachange.dto.AdminChangeResponse;
import com.toadzip.backend.datachange.dto.AdminDocumentEvidence;
import com.toadzip.backend.datachange.repository.AdminDataChangeRepository;
import java.util.List;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * 단지와 그 주택형의 관리자 변경 이력. 단지 상세의 변경 이력 화면이 읽는다. before·after는 바꾸기 전에 떠 둔 값(레코드·맵)이고
 * JSON으로 남긴다. 이미 JSON으로 만든 문자열은 따옴표 문자열 하나로 저장되므로 받지 않는다.
 */
@Component
public class ComplexChangeHistory {

    private static final String RESOURCE_TYPE = "COMPLEX";
    private static final int PAGE_SIZE = 20;

    private final AdminDataChangeRepository changes;
    private final ObjectMapper json;

    public ComplexChangeHistory(AdminDataChangeRepository changes, ObjectMapper json) {
        this.changes = changes;
        this.json = json;
    }

    public void record(long complexId, String action, String actor, Object before, Object after) {
        requireValues(before, after);
        changes.save(new AdminDataChange(RESOURCE_TYPE, complexId, action, actor,
                json.writeValueAsString(before), json.writeValueAsString(after)));
    }

    /** 관리자가 확인한 PDF 근거(evidence)가 있으면 변경 후 값에 documentEvidence로 붙여 남긴다. */
    public void record(long complexId, String action, String actor, Object before, Object after,
            AdminDocumentEvidence evidence) {
        requireValues(before, after);
        var audited = (ObjectNode) json.valueToTree(after);
        if (evidence != null) {
            audited.set("documentEvidence", json.valueToTree(evidence));
        }
        record(complexId, action, actor, before, audited);
    }

    private static void requireValues(Object before, Object after) {
        if (before instanceof String || after instanceof String) {
            throw new IllegalArgumentException("변경 이력 값은 JSON 문자열이 아니라 값 객체로 넘긴다.");
        }
    }

    /** 최근 변경부터 한 쪽에 20건. */
    public List<AdminChangeResponse> page(long complexId, int page) {
        return changes.findByResourceTypeAndResourceIdOrderByIdDesc(RESOURCE_TYPE, complexId,
                PageRequest.of(page, PAGE_SIZE)).stream().map(AdminChangeResponse::from).toList();
    }
}
