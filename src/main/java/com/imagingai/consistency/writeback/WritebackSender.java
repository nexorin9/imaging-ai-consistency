package com.imagingai.consistency.writeback;

/** 写回出站发送点；默认接 ModelEvalWritebackClient，测试层可注入故障。 */
@FunctionalInterface
public interface WritebackSender {
    WritebackResponse send(WritebackRecord record) throws WritebackException;
}
