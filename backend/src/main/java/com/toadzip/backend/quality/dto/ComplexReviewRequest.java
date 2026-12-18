package com.toadzip.backend.quality.dto;

import com.toadzip.backend.housing.domain.ComplexReviewOutcome;
import com.toadzip.backend.quality.domain.ComplexVerificationField;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.hibernate.validator.constraints.UniqueElements;

public record ComplexReviewRequest(
        @NotNull @Min(0) Long version,
        @NotNull @Min(0) Long reviewId,
        @NotBlank @Pattern(regexp = "[a-f0-9]{64}") String snapshotToken,
        @NotEmpty @Size(max = 6)
        @UniqueElements(message = "확인 항목을 중복 선택할 수 없습니다.")
        List<@NotNull ComplexVerificationField> fields,
        @NotNull ComplexReviewOutcome outcome,
        @Size(max = 2048)
        @Pattern(regexp = "(?i)^(?:https?://[a-z0-9.\\-]+(?::\\d+)?"
                + "(?:[/?#][A-Za-z0-9\\-._~:/?#\\[\\]@!$&'()*+,;=%]*)?)?$",
                message = "근거 URL은 올바른 HTTP 또는 HTTPS 주소여야 합니다.")
        String evidenceUrl,
        @NotBlank @Size(max = 2000) String evidenceNote
) { }
