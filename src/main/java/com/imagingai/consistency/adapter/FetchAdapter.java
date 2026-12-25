package com.imagingai.consistency.adapter;

/** 取数端口：真实 PACS / RIS / 厂商清单适配器都实现它，禁止业务层直连具体协议。 */
public interface FetchAdapter<T> {

    FetchResult<T> fetch(FetchQuery query) throws FetchException;
}
