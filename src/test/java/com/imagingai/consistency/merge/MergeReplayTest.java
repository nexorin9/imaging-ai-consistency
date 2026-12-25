package com.imagingai.consistency.merge;

import com.imagingai.consistency.modelgateway.MergeConclusion;
import com.imagingai.consistency.modelgateway.MergeRequest;
import com.imagingai.consistency.modelgateway.ModelGateway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/** 语义归并重放：首次 1 次、二次 0 次、模板版本变化重调、模型名变化重调。 */
class MergeReplayTest {

    @TempDir
    Path tempDir;

    private static final String TEMPLATE = "site-merge-v1";

    private static final class StubGateway implements ModelGateway {
        private final String modelName;
        private int calls;

        private StubGateway(String modelName) {
            this.modelName = modelName;
        }

        @Override
        public MergeConclusion merge(MergeRequest request) {
            calls++;
            return new MergeConclusion(request.cacheKey(), "右下肺", "两侧同义，指同一病灶",
                    modelName, request.promptHash(), "2026-12-19T00:00:00Z");
        }

        @Override
        public String modelName() {
            return modelName;
        }

        @Override
        public int callCount() {
            return calls;
        }
    }

    private static List<MergeRequest> requests(String template) {
        List<MergeRequest> out = new ArrayList<>();
        for (int i = 1; i <= 3; i++) {
            out.add(new MergeRequest("BATCH-1", "EXAM-M00" + i,
                    "右下肺见结节影", "右肺下叶结节", template));
        }
        return out;
    }

    private static List<MergeConclusion> replay(CachedModelGateway gateway, List<MergeRequest> requests) {
        List<MergeConclusion> out = new ArrayList<>();
        for (MergeRequest r : requests) {
            out.add(gateway.merge(r));
        }
        return out;
    }

    @Test
    void 四组断言首次二次模板变化模型变化() throws Exception {
        Path db = tempDir.resolve("merge.db");
        String url = "jdbc:sqlite:" + db.toAbsolutePath();
        List<MergeConclusion> first;

        // 1) 首次：缓存缺失，每例各调 1 次，共 3 次。
        try (MergeCacheStore store = new MergeCacheStore(url)) {
            StubGateway stub = new StubGateway("model-a");
            CachedModelGateway cached = new CachedModelGateway(stub, store);
            first = replay(cached, requests(TEMPLATE));
            assertEquals(3, stub.callCount());
            assertEquals(3, store.count());
            assertNotEquals(first.get(0).cacheKey(), first.get(1).cacheKey());
        }

        // 2) 第二次同批：库重开后仍命中，调用次数 0，结论逐条相等。
        try (MergeCacheStore store = new MergeCacheStore(url)) {
            StubGateway stub = new StubGateway("model-a");
            CachedModelGateway cached = new CachedModelGateway(stub, store);
            List<MergeConclusion> second = replay(cached, requests(TEMPLATE));
            assertEquals(0, stub.callCount(), "同批重放不得再调模型");
            assertEquals(first, second, "结论必须逐条相等");

            // 3) 提示模板版本变化：键变化，缓存失效并重新调用。
            StubGateway changedTemplate = new StubGateway("model-a");
            CachedModelGateway cached2 = new CachedModelGateway(changedTemplate, store);
            List<MergeConclusion> third = replay(cached2, requests("site-merge-v2"));
            assertEquals(3, changedTemplate.callCount(), "模板版本变化必须重调");
            assertNotEquals(first.get(0).cacheKey(), third.get(0).cacheKey());

            // 4) 模型名变化：键不变但模型名不匹配，缓存失效并重新调用。
            StubGateway changedModel = new StubGateway("model-b");
            CachedModelGateway cached3 = new CachedModelGateway(changedModel, store);
            List<MergeConclusion> fourth = replay(cached3, requests(TEMPLATE));
            assertEquals(3, changedModel.callCount(), "模型名变化必须重调");
            assertEquals("model-b", fourth.get(0).modelName());
            assertEquals(first.get(0).cacheKey(), fourth.get(0).cacheKey());
        }
        System.out.println("MERGE_REPLAY first_calls=3 second_calls=0 template_change_calls=3"
                + " model_change_calls=3 conclusions_equal=true");
    }
}
