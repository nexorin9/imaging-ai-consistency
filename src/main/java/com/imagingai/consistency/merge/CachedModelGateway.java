package com.imagingai.consistency.merge;

import com.imagingai.consistency.modelgateway.MergeConclusion;
import com.imagingai.consistency.modelgateway.MergeRequest;
import com.imagingai.consistency.modelgateway.ModelGateway;

import java.sql.SQLException;
import java.util.Objects;
import java.util.Optional;

/**
 * 缓存装饰器：同键命中且不因模型名/提示模板变化而失效时，直接重放落库结论。
 * 模型调用只发生在缓存缺失或失效时。
 */
public final class CachedModelGateway implements ModelGateway {

    private final ModelGateway delegate;
    private final MergeCacheStore store;

    public CachedModelGateway(ModelGateway delegate, MergeCacheStore store) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.store = Objects.requireNonNull(store, "store");
    }

    @Override
    public MergeConclusion merge(MergeRequest request) {
        String key = request.cacheKey();
        try {
            Optional<MergeConclusion> hit = store.get(key);
            if (hit.isPresent()) {
                MergeConclusion cached = hit.get();
                boolean stillValid = cached.modelName().equals(delegate.modelName())
                        && cached.promptHash().equals(request.promptHash());
                if (stillValid) {
                    return cached;
                }
            }
            MergeConclusion fresh = delegate.merge(request);
            if (!key.equals(fresh.cacheKey())
                    || !delegate.modelName().equals(fresh.modelName())
                    || !request.promptHash().equals(fresh.promptHash())) {
                throw new IllegalStateException("模型结论未写全键 / 模型名 / prompt_hash，拒绝入缓存");
            }
            store.put(fresh);
            return fresh;
        } catch (SQLException e) {
            throw new IllegalStateException("归并缓存读写失败：" + e.getMessage(), e);
        }
    }

    @Override
    public String modelName() {
        return delegate.modelName();
    }

    @Override
    public int callCount() {
        return delegate.callCount();
    }
}
