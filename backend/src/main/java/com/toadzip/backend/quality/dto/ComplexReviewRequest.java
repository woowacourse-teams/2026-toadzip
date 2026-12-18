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
        // 호스트는 영숫자·점·하이픈 또는 IPv6, userinfo는 받지 않는다. 경로·쿼리는 URI 허용 문자와
        // 공백·제어 문자가 아닌 비ASCII 문자(한글 경로 등)를 받고, % 뒤에는 16진수 두 자리가 와야 한다.
        @Pattern(regexp = "(?i)^(?:https?://(?:[a-z0-9.\\-]+|\\[[0-9a-f:.]+\\])(?::\\d+)?"
                + "(?:[/?#](?:[a-z0-9\\-._~:/?#\\[\\]@!$&'()*+,;=]|%[0-9a-f]{2}|[^\\x00-\\x7F\\p{Z}\\p{Cc}])*)?)?$",
                message = "근거 URL은 올바른 HTTP 또는 HTTPS 주소여야 합니다.")
        String evidenceUrl,
        @NotBlank @Size(max = 2000) String evidenceNote
) { }
