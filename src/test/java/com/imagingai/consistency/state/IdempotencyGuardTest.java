package com.imagingai.consistency.state;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** 幂等键、重复批次下达、IM 回调 event_id 去重与并发同键写回。 */
class IdempotencyGuardTest {

    @TempDir
    Path temp;

    @Test
    void idempotencyKeyIsPersistedWithUniqueIndex() throws Exception {
        String url = url("idem.db");
        try (StateStore store = new StateStore(url)) {
            IdempotencyGuard guard = new IdempotencyGuard(store);
            assertTrue(guard.register("B-1", "v3.2", "EXAM-0001"));
            assertFalse(guard.register("B-1", "v3.2", "EXAM-0001"));
            assertTrue(guard.exists("B-1", "v3.2", "EXAM-0001"));
            assertFalse(guard.exists("B-1", "v3.2", "EXAM-0002"));
            assertEquals("B-1|v3.2|EXAM-0001", IdempotencyKey.of("B-1", "v3.2", "EXAM-0001").value());
            assertThrows(IllegalArgumentException.class,
                    () -> IdempotencyKey.of("B-1", "", "EXAM-0001"));
            assertThrows(IllegalArgumentException.class,
                    () -> IdempotencyKey.of("B|1", "v3.2", "EXAM-0001"));
        }
        try (StateStore reopened = new StateStore(url)) {
            assertTrue(new IdempotencyGuard(reopened).exists("B-1", "v3.2", "EXAM-0001"));
        }
    }

    @Test
    void duplicateBatchDispatchReusesExistingBatchWithoutFetchingAgain() throws Exception {
        try (StateStore store = new StateStore(url("dispatch.db"))) {
            IdempotencyGuard guard = new IdempotencyGuard(store);
            AtomicInteger fetches = new AtomicInteger();
            Runnable fetch = fetches::incrementAndGet;

            assertEquals("B-1", guard.dispatchBatch("B-1", "CT 肺结节 AI", "v3.2", 60, fetch));
            assertEquals("B-1", guard.dispatchBatch("B-1", "CT 肺结节 AI", "v3.2", 60, fetch));
            assertEquals("B-1", guard.dispatchBatch("B-1", "CT 肺结节 AI", "v3.2", 999, fetch));

            assertEquals(1, fetches.get());
            assertEquals(1, store.countBatches());
            assertEquals(60, store.plannedCountOf("B-1"));
        }
    }

    @Test
    void duplicateEventIdIsDroppedWithoutSecondStateTransition() throws Exception {
        try (StateStore store = new StateStore(url("events.db"))) {
            store.createBatch("B-1", "CT 肺结节 AI", "v3.2", 10);
            BatchStateMachine machine = new BatchStateMachine(store);
            IdempotencyGuard guard = new IdempotencyGuard(store);
            AtomicInteger transitions = new AtomicInteger();
            Runnable transition = () -> {
                try {
                    machine.advance("B-1", BatchState.FETCHED, "回调", "首次 event_id");
                    transitions.incrementAndGet();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            };

            assertTrue(guard.acceptEvent("EV-1", "B-1", transition));
            assertFalse(guard.acceptEvent("EV-1", "B-1", transition));
            assertFalse(guard.acceptEvent("EV-1", "B-1", transition));
            assertEquals(1, transitions.get());
            assertEquals(1, store.countCallbackEvents());
            assertEquals(1, machine.auditOf("B-1").size());
            assertEquals(BatchState.FETCHED, machine.stateOf("B-1"));
        }
    }

    @Test
    void concurrentSameKeyWriteBackReachesOutboundOnlyOnce() throws Exception {
        try (StateStore store = new StateStore(url("concurrent.db"))) {
            IdempotencyGuard guard = new IdempotencyGuard(store);
            int threads = 16;
            ExecutorService pool = Executors.newFixedThreadPool(threads);
            CountDownLatch start = new CountDownLatch(1);
            AtomicInteger outboundCalls = new AtomicInteger();
            List<String> results = Collections.synchronizedList(new ArrayList<>());
            List<Throwable> errors = Collections.synchronizedList(new ArrayList<>());
            for (int i = 0; i < threads; i++) {
                pool.submit(() -> {
                    try {
                        start.await();
                        boolean first = guard.writeBackOnce("B-1", "v3.2", "EXAM-0001",
                                () -> {
                                    outboundCalls.incrementAndGet();
                                    return "RC-9001";
                                });
                        results.add(first ? "FIRST" : "REUSE");
                    } catch (Throwable t) {
                        errors.add(t);
                    }
                });
            }
            start.countDown();
            pool.shutdown();
            assertTrue(pool.awaitTermination(20, TimeUnit.SECONDS));
            assertTrue(errors.isEmpty(), () -> errors.toString());
            assertEquals(1, outboundCalls.get());
            assertEquals(1, results.stream().filter("FIRST"::equals).count());
            assertEquals(threads - 1, results.stream().filter("REUSE"::equals).count());
            assertEquals("RC-9001", guard.receiptOf("B-1", "v3.2", "EXAM-0001"));
        }
    }

    private String url(String file) {
        return "jdbc:sqlite:" + temp.resolve(file);
    }
}
