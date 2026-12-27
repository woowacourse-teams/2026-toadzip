package com.toadzip.backend.announcement.home.service;

import com.toadzip.backend.announcement.domain.SourceKey;
import com.toadzip.backend.announcement.home.dto.AgencyHomeSupply;
import java.util.Optional;

/** 기관에 공고의 공급 규모를 묻는다. 외부 요청이라 트랜잭션 밖에서 부른다. */
public interface AgencyHomeSupplies {

    /** 기관이 알려 주지 않는 공고이거나 지금 물을 수 없으면 비어 있다. */
    Optional<AgencyHomeSupply> find(SourceKey announcement);
}
