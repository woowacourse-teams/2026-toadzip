package com.toadzip.backend.announcement.home.service;

import com.toadzip.backend.announcement.home.dto.KnownBuilding;
import java.util.Collection;
import java.util.List;

/** 매입임대 건물의 공개 목록. */
public interface KnownBuildings {

    /** 도로명과 건물번호(`강변북길 261`)가 같은 건물. 도로명은 시·군·구마다 겹칠 수 있어 같은 곳인지는 부른 쪽이 주소로 다시 본다. */
    List<KnownBuilding> findAllAt(Collection<String> roadNumbers);
}
