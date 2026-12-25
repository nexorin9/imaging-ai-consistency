package com.imagingai.consistency.modelgateway;

/**
 * 语义归并接口。业务层只依赖它；具体协议实现（OpenAI-compatible / 本地模型 / 院自建端点）
 * 在后续模型网关任务里实现，不能反向让业务层依赖厂商 SDK。
 */
public interface ModelGateway {

    MergeConclusion merge(MergeRequest request);

    /** 当前模型标识；变更即触发缓存失效。 */
    String modelName();

    /** 真实模型调用累计次数；缓存命中不得增加。 */
    int callCount();
}
