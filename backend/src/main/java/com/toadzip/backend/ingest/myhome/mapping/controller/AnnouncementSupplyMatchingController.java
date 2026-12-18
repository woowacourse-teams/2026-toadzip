package com.toadzip.backend.ingest.myhome.mapping.controller;

import com.toadzip.backend.ingest.myhome.mapping.dto.AnnouncementSupplyMatching.ComplexOption;
import com.toadzip.backend.ingest.myhome.mapping.dto.AnnouncementSupplyMatching.HousingTypeOption;
import com.toadzip.backend.ingest.myhome.mapping.service.AnnouncementSupplyCandidateService;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/admin/ingest/announcement-supply-matches")
public class AnnouncementSupplyMatchingController {
    private final AnnouncementSupplyCandidateService candidates;

    @GetMapping("/complexes")
    public List<ComplexOption> complexes(
            @RequestParam @NotBlank(message = "단지 이름 또는 주소를 입력해 주세요.")
            @Size(max = 100, message = "단지 이름 또는 주소는 100자 이하여야 합니다.") String query,
            @RequestParam(defaultValue = "")
            @Pattern(regexp = "\\p{javaWhitespace}*(?:\\d{1,30})?\\p{javaWhitespace}*",
                    message = "PNU는 숫자 1~30자로 입력해 주세요.") String pnu) {
        return candidates.complexes(query, pnu);
    }

    @GetMapping("/complexes/{complexId}/housing-types")
    public List<HousingTypeOption> types(@PathVariable long complexId) {
        return candidates.housingTypes(complexId);
    }
}
