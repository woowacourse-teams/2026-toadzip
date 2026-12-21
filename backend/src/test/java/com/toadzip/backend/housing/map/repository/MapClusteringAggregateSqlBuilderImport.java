package com.toadzip.backend.housing.map.repository;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;

/** 패키지 밖 테스트 구성이 package-private 운영 빈을 클래스로 참조할 수 있게 같은 패키지에서 대신 가져온다. */
@TestConfiguration(proxyBeanMethods = false)
@Import(MapClusteringAggregateSqlBuilder.class)
public class MapClusteringAggregateSqlBuilderImport {
}
