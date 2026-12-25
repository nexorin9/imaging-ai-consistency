package com.imagingai.consistency.modelgateway;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 提示与结构契约：模板渲染快照 + 结构校验 + 模型越权视为协议错误并降级 + 版本参与缓存键。 */
class MergePromptContractTest {

    private final MergePromptTemplate template = MergePromptTemplate.loadDefault();

    @Test
    void promptTemplateRenderSnapshotContainsOnlyAttributesAndVersion() {
        assertEquals("v1", template.version());
        MergeRequest request = new MergeRequest("B-1", "EXAM-0001",
                "患者李四 住院号 87654321 右下肺 8.2mm 1个 EXAM-0001",
                "RPT-0009 右下肺野 8.0mm 1个", "v1");
        String rendered = template.render(request);
        assertTrue(rendered.contains("报告侧属性值：右下肺 8.2mm 1个"));
        assertTrue(rendered.contains("标注侧属性值：右下肺野 8.0mm 1个"));
        assertTrue(rendered.contains("提示模板版本：v1"));
        assertFalse(Deidentifier.containsPatientIdentifier(rendered));
        assertFalse(rendered.contains("李四"));
        assertFalse(rendered.contains("87654321"));
        assertTrue(template.systemPrompt().contains("只做同义异述归并这一层"));
        assertFalse(template.systemPrompt().contains("姓名"));

        MergeRequest otherVersion = new MergeRequest("B-1", "EXAM-0001", "右下肺", "右下肺野", "v2");
        assertNotEquals(request.cacheKey(), otherVersion.cacheKey());
        assertTrue(request.cacheKey().endsWith("|v1"));
    }

    @Test
    void structuredConclusionContractValidatesRequiredFields() {
        List<MergeFinding> findings = MergeShape.parse("{\"findings\":[{"
                + "\"ai_text\":\"右下肺野\",\"report_text\":\"右下肺\","
                + "\"same_object\":true,\"reason\":\"同义归一\"}]}");
        assertEquals(1, findings.size());
        assertEquals("右下肺野", findings.get(0).aiText());
        assertTrue(findings.get(0).sameObject());

        ModelGatewayException missing = assertThrows(ModelGatewayException.class,
                () -> MergeShape.parse("{\"findings\":[{\"ai_text\":\"右下肺野\"}]}"));
        assertEquals("MODEL_SCHEMA", missing.errorCode());
        ModelGatewayException wrongType = assertThrows(ModelGatewayException.class,
                () -> MergeShape.parse("{\"findings\":[{\"ai_text\":\"右下肺野\","
                        + "\"report_text\":\"右下肺\",\"same_object\":1,\"reason\":\"r\"}]}"));
        assertEquals("MODEL_SCHEMA", wrongType.errorCode());
    }

    @Test
    void overreachFieldsAreTreatedAsProtocolErrorAndDegrade() {
        ModelGatewayException rate = assertThrows(ModelGatewayException.class,
                () -> MergeShape.parse("{\"findings\":[{\"ai_text\":\"右下肺野\","
                        + "\"report_text\":\"右下肺\",\"same_object\":true,\"reason\":\"r\"}],"
                        + "\"consistency_rate\":0.95}"));
        assertEquals("MODEL_PROTOCOL", rate.errorCode());
        ModelGatewayException denom = assertThrows(ModelGatewayException.class,
                () -> MergeShape.parse("{\"findings\":[{\"ai_text\":\"右下肺野\","
                        + "\"report_text\":\"右下肺\",\"same_object\":true,\"reason\":\"r\","
                        + "\"denominator\":50}]}"));
        assertEquals("MODEL_PROTOCOL", denom.errorCode());

        // 用会输出越权字段的本地替身验证「视为协议错误并降级」
        ModelGateway overreaching = new ModelGateway() {
            @Override
            public MergeConclusion merge(MergeRequest request) {
                throw new ModelGatewayException("MODEL_PROTOCOL",
                        "模型输出越权字段 consistency_rate，视为协议错误并降级");
            }

            @Override
            public String modelName() {
                return "overreach-stub";
            }

            @Override
            public int callCount() {
                return 1;
            }
        };
        DegradedModelGateway degraded = new DegradedModelGateway(overreaching, 2,
                com.imagingai.consistency.parse.SiteSynonyms.loadDefault());
        DegradedMergeResult result = degraded.mergeWithDegradation(new MergeRequest(
                "B-1", "EXAM-0001", "右下肺 8.2mm 1个", "右下肺野 8.0mm 1个", "v1"));
        assertTrue(result.degraded());
        assertEquals("MODEL_PROTOCOL", result.errorCode());
        assertEquals("右下肺", result.conclusion().canonicalSite());
        assertEquals(1, degraded.degradedCount());
    }
}
