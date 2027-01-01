package com.toadzip.backend.correction.apply.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.announcement.complex.domain.AgencyComplex;
import com.toadzip.backend.announcement.complex.repository.AgencyComplexRepository;
import com.toadzip.backend.correction.publication.service.PdfPublicationFixture;
import com.toadzip.backend.correction.publication.service.PdfPublicationFixture.Candidate;
import com.toadzip.backend.global.config.IntegrationTest;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.location.domain.JusoAddress;
import com.toadzip.backend.location.repository.external.JusoAddressClient;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.ObjectMapper;

/**
 * 단지 찾기(/supply-corrections/complex-resolutions)가 주소 검색을 기다리는 동안 DB 트랜잭션을 잡지 않는지 본다. 테스트 트랜잭션으로
 * 감싸면 서버가 트랜잭션을 여는 시점을 볼 수 없어 준비물을 커밋해 두고 부른다. 단지 찾기 규칙은 SupplyCorrectionIntegrationTest가 본다.
 */
@IntegrationTest
class ComplexResolutionIntegrationTest {
    private static final String LOT = "서울특별시 중구 태평로1가 757";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private PdfPublicationFixture fixture;
    @Autowired private AgencyComplexRepository agencyComplexes;
    @Autowired private JusoAddressClient juso;

    @Test
    void 공고문_단지_주소가_지번이면_트랜잭션을_열기_전에_주소_검색으로_필지를_찾아_그_필지의_단지를_잇는다() throws Exception {
        Candidate candidate = fixture.candidate();
        List<Boolean> transactionActive = parcelOf(candidate);

        resolution(candidate, LOT)
                .andExpect(jsonPath("$.data.complexes[0].outcome").value("LINKED"))
                .andExpect(jsonPath("$.data.complexes[0].housingComplexName").value(candidate.complexName()));

        assertThat(transactionActive).containsExactly(false);
    }

    @Test
    void 같은_도의_다른_시에_있는_같은_도로명과_건물번호의_단지에는_잇지_않는다() throws Exception {
        // 도로명은 시·군 안에서만 고유하다. 안산시 중앙로 100의 단지를 수원시 중앙로 100의 단지로 보면 안 된다.
        Candidate candidate = fixture.candidateAt("경기도 안산시 단원구 " + fixture.uniqueRoad() + " 100");
        String sameRoad = candidate.address().replace("안산시 단원구", "수원시 팔달구");

        for (String written : List.of(sameRoad, sameRoad.replace("경기도 ", ""))) {
            resolution(candidate, written).andExpect(jsonPath("$.data.complexes[0].outcome").value("NEW"));
        }
        for (String written : List.of(candidate.address(), candidate.address().replace(" 단원구", ""))) {
            resolution(candidate, written).andExpect(jsonPath("$.data.complexes[0].outcome").value("LINKED"));
        }
    }

    @Test
    void 준비_단지_주소가_지번이어도_트랜잭션을_열기_전에_주소_검색으로_필지를_찾아_그_필지의_단지를_잇는다() throws Exception {
        Candidate candidate = fixture.candidate();
        agencyComplexes.saveAndFlush(AgencyComplex.observe(candidate.notice(), "기관 단지명", LOT, null));
        List<Boolean> transactionActive = parcelOf(candidate);

        resolution(candidate, null)
                .andExpect(jsonPath("$.data.complexes[0].outcome").value("LINKED"))
                .andExpect(jsonPath("$.data.complexes[0].housingComplexName").value(candidate.complexName()));

        assertThat(transactionActive).containsExactly(false);
    }

    @Test
    void 짝이_될_수_없는_준비_단지의_지번_주소는_검색하지_않는다() throws Exception {
        // 준비 단지가 여럿이면 지번 주소 준비 단지는 연결 단지가 있어야 공고문 단지와 짝이 된다.
        Candidate candidate = fixture.candidate();
        agencyComplexes.saveAndFlush(AgencyComplex.observe(candidate.notice(), "기관 단지 가", LOT, null));
        agencyComplexes.saveAndFlush(AgencyComplex.observe(candidate.notice(), "기관 단지 나",
                "서울특별시 중구 태평로1가 758", null));

        resolution(candidate, candidate.address())
                .andExpect(jsonPath("$.data.complexes[0].outcome").value("LINKED"))
                .andExpect(jsonPath("$.data.complexes[0].housingComplexName").value(candidate.complexName()));

        verify(juso, never()).search(anyString(), anyInt());
    }

    /** 주소 검색이 LOT의 필지 하나를 돌려주고, 그 필지의 도로명주소가 후보 단지의 주소다. 돌려주는 목록은 검색 때 트랜잭션이 열려 있었는지다. */
    private List<Boolean> parcelOf(Candidate candidate) {
        var parcel = new JusoAddress(candidate.address(), LOT, "1114010100", "111403100001", false, 1, 0, false, 757, 0);
        List<Boolean> transactionActive = new ArrayList<>();
        doAnswer(call -> {
            transactionActive.add(TransactionSynchronizationManager.isActualTransactionActive());
            return List.of(parcel);
        }).when(juso).search(LOT, 5);
        return transactionActive;
    }

    /** 공급표 단지 하나의 단지 찾기. overviewAddress가 있으면 공고문 단지 개요에 그 주소를 적는다. */
    private ResultActions resolution(Candidate candidate, String overviewAddress) throws Exception {
        var request = json.createObjectNode().put("rentalType", RentalType.HAPPY_HOUSING.name());
        var overviews = request.putArray("overviews");
        if (overviewAddress != null) {
            overviews.addObject().put("name", "단지").put("address", overviewAddress);
        }
        request.putArray("sheetComplexNames").add("단지");
        return mvc.perform(post("/api/admin/announcements/" + candidate.notice().getId()
                        + "/supply-corrections/complex-resolutions").with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType("application/json").content(json.writeValueAsString(request)))
                .andExpect(status().isOk());
    }
}
