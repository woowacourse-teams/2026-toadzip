package com.toadzip.backend.ingest.collection.fixture;

import com.toadzip.backend.ingest.myhome.collection.complex.domain.MyHomeComplexSourceSnapshot;
import com.toadzip.backend.ingest.myhome.collection.complex.domain.projection.MyHomeComplexSourceView;
import java.time.Instant;

/** 원천 행 Entity 없이 정제 테스트에 넘길 마이홈 원천 View를 만든다. 수명주기 값은 테스트가 직접 정한다. */
public final class MyHomeSourceViews {

    private MyHomeSourceViews() {
    }

    public static MyHomeComplexSourceView complex(MyHomeComplexSourceSnapshot snapshot) {
        return MyHomeComplexSourceView.read(null, null, snapshot);
    }

    public static MyHomeComplexSourceView complex(MyHomeComplexSourceSnapshot snapshot, Instant collectedAt) {
        return MyHomeComplexSourceView.read(null, collectedAt, snapshot);
    }

    public static MyHomeComplexSourceView collectedAt(MyHomeComplexSourceView source, Instant collectedAt) {
        return MyHomeComplexSourceView.read(source.getId(), collectedAt, source.snapshot());
    }

    /** 같은 행이 바뀐 내용으로 다시 수집된 경우. */
    public static MyHomeComplexSourceView replaced(MyHomeComplexSourceView source, MyHomeComplexSourceSnapshot snapshot) {
        return MyHomeComplexSourceView.read(source.getId(), source.getCollectedAt(), snapshot);
    }
}
