package com.toadzip.backend.global.config;

import org.springframework.test.context.TestContext;
import org.springframework.test.context.TestExecutionListener;

/** 캐시된 컨텍스트를 다음 테스트가 이어 쓰므로, 한 테스트가 정한 시각이 다음 테스트로 새지 않게 되돌린다. */
public class TestClockResetListener implements TestExecutionListener {

    @Override
    public void afterTestMethod(TestContext testContext) {
        // 컨텍스트가 없는 테스트에서 getApplicationContext()를 부르면 컨텍스트를 새로 띄운다.
        if (!testContext.hasApplicationContext()) {
            return;
        }
        testContext.getApplicationContext().getBeanProvider(TestClock.class).ifAvailable(TestClock::reset);
    }
}
