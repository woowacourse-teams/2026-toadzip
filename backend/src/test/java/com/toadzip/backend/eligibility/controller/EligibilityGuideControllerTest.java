package com.toadzip.backend.eligibility.controller;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.admin.configuration.AdminSecurityConfiguration;
import com.toadzip.backend.eligibility.domain.EligibilityAvailability;
import com.toadzip.backend.eligibility.domain.EligibilityContent.SupplyTarget;
import com.toadzip.backend.eligibility.domain.EligibilityGuide;
import com.toadzip.backend.eligibility.domain.EligibilityGuide.Applicant;
import com.toadzip.backend.eligibility.domain.EligibilityGuide.Limit;
import com.toadzip.backend.eligibility.domain.EligibilityGuide.TargetApplicants;
import com.toadzip.backend.eligibility.dto.EligibilityGuideResponse;
import com.toadzip.backend.eligibility.exception.EligibilityNotFoundException;
import com.toadzip.backend.eligibility.service.EligibilityGuideService;
import com.toadzip.backend.global.config.ClockConfig;
import com.toadzip.backend.global.security.JsonAccessDeniedHandler;
import com.toadzip.backend.global.security.JsonAuthenticationEntryPoint;
import com.toadzip.backend.global.security.SecurityConfiguration;
import com.toadzip.backend.global.security.SecurityErrorResponseWriter;
import com.toadzip.backend.privacy.repository.PrivacyNoticeCatalog;
import com.toadzip.backend.user.repository.UserRepository;
import com.toadzip.backend.user.service.SocialLoginFailureHandler;
import com.toadzip.backend.user.service.SocialLoginSuccessHandler;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** 신청자격 안내는 로그인하지 않은 사람에게도 열려 있다. 실제 보안 설정을 함께 올려 본다. */
@WebMvcTest(EligibilityGuideController.class)
@Import({AdminSecurityConfiguration.class, SecurityConfiguration.class, ClockConfig.class,
        JsonAuthenticationEntryPoint.class, JsonAccessDeniedHandler.class, SecurityErrorResponseWriter.class})
class EligibilityGuideControllerTest {
    private static final String ENDPOINT = "/api/v2/announcements/{id}/eligibility-guide";

    @Autowired private MockMvc mvc;
    @MockitoBean private EligibilityGuideService guides;
    @MockitoBean private UserRepository users;
    @MockitoBean private SocialLoginSuccessHandler socialLoginSuccessHandler;
    @MockitoBean private SocialLoginFailureHandler socialLoginFailureHandler;
    @MockitoBean private PrivacyNoticeCatalog notices;

    @Test
    void 로그인하지_않아도_대상별_신청자격을_읽는다() throws Exception {
        when(guides.guide(7)).thenReturn(EligibilityGuideResponse.of(9, new EligibilityGuide(
                List.of(new TargetApplicants(List.of(new SupplyTarget("청년", "소득 있음")), List.of(new Applicant(
                        List.of("청년"), List.of("만 19~39세"),
                        List.of(new Limit("총자산", "2억 5,100만원 이하", List.of("신청하는 본인 기준"))), List.of(), 5, true)))),
                List.of(), List.of("외국인은 신청할 수 없습니다."))));

        mvc.perform(get(ENDPOINT, 7)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.announcementId").value(9))
                .andExpect(jsonPath("$.data.availability").value("AVAILABLE"))
                .andExpect(jsonPath("$.data.targets[0].supplyTargets[0].label").value("청년"))
                .andExpect(jsonPath("$.data.targets[0].supplyTargets[0].applicationCondition").value("소득 있음"))
                .andExpect(jsonPath("$.data.targets[0].applicants[0].who[0]").value("만 19~39세"))
                .andExpect(jsonPath("$.data.targets[0].applicants[0].limits[0].text").value("2억 5,100만원 이하"))
                .andExpect(jsonPath("$.data.targets[0].applicants[0].page").value(5))
                .andExpect(jsonPath("$.data.targets[0].applicants[0].unresolved").value(true))
                .andExpect(jsonPath("$.data.unlinked").isEmpty())
                .andExpect(jsonPath("$.data.others[0]").value("외국인은 신청할 수 없습니다."));
    }

    @Test
    void 자격을_정리하지_않은_공고는_이유와_빈_목록을_받는다() throws Exception {
        when(guides.guide(7)).thenReturn(
                EligibilityGuideResponse.unavailable(7, EligibilityAvailability.NOT_STRUCTURED));

        mvc.perform(get(ENDPOINT, 7)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.availability").value("NOT_STRUCTURED"))
                .andExpect(jsonPath("$.data.targets").isEmpty());
    }

    @Test
    void 공개하지_않은_공고는_찾을_수_없다() throws Exception {
        when(guides.guide(7)).thenThrow(new EligibilityNotFoundException());

        mvc.perform(get(ENDPOINT, 7)).andExpect(status().isNotFound());
    }
}
