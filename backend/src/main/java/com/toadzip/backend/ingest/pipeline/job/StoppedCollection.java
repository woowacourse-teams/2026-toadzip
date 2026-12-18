package com.toadzip.backend.ingest.pipeline.job;

import java.util.function.Consumer;
import java.util.function.Supplier;

/** 수집하며 묶음마다 정제하는 단계에서, 수집이 예외로 멈췄을 때의 처리. */
final class StoppedCollection {

    private StoppedCollection() {
    }

    /** 수집이 예외로 멈춰도 그때까지 정제하며 본 실패는 실패 목록에 남기고 멈춘 원인을 그대로 던진다. */
    static <T> T recording(Supplier<T> collection, Consumer<RuntimeException> abandon) {
        try {
            return collection.get();
        }
        catch (RuntimeException stopped) {
            abandon.accept(stopped);
            throw stopped;
        }
    }
}
