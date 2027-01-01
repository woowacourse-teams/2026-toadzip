package com.toadzip.backend.ingest.kapt.repository;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.core.io.Resource;

/**
 * 공공데이터포털은 API 묶음마다 하루 호출 수를 제한한다. 공용관리비는 단지 한 곳에 17번을 부르므로, 하루 여덟 번 도는 자동 실행이 모두
 * 끝나도 하루 5,000번을 넘지 않게 기본값을 정했다.
 *
 * @param infosPerRun 실행 한 번에 기본정보를 받을 단지 수
 * @param feesPerRun 실행 한 번에 관리비를 받을 단지 수
 * @param requestInterval 요청 사이 간격
 * @param initialData 아직 받지 못한 단지와 달을 먼저 채울 K-apt 자료실 엑셀의 값
 */
@ConfigurationProperties(prefix = "ingest.kapt")
public record KaptProperties(
        @DefaultValue("https://apis.data.go.kr/1613000") String baseUrl,
        @DefaultValue("600") int infosPerRun,
        @DefaultValue("35") int feesPerRun,
        @DefaultValue("200ms") Duration requestInterval,
        @DefaultValue("classpath:kapt/initial-20270101.tsv") Resource initialData
) {
}
