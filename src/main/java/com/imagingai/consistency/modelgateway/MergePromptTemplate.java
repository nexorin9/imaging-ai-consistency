package com.imagingai.consistency.modelgateway;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * 语义归并提示模板（版本化）：只给两侧部位 / 尺寸 / 数量属性值与句式特征，
 * 要求输出 same_object 与 reason；模板版本参与归并结论缓存键。
 */
public final class MergePromptTemplate {

    public static final String RESOURCE = "/prompts/semantic-merge-v1.txt";

    private final String version;
    private final String systemPrompt;
    private final String userTemplate;

    private MergePromptTemplate(String version, String systemPrompt, String userTemplate) {
        this.version = version;
        this.systemPrompt = systemPrompt;
        this.userTemplate = userTemplate;
    }

    public static MergePromptTemplate loadDefault() {
        try (InputStream in = MergePromptTemplate.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("提示模板资源不存在：classpath:" + RESOURCE);
            }
            return parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("提示模板读取失败：" + RESOURCE, e);
        }
    }

    /** 解析模板文件头 version 与 system / user 两段。 */
    public static MergePromptTemplate parse(String raw) {
        String version = null;
        String system = null;
        StringBuilder user = new StringBuilder();
        for (String line : raw.split("\r\n|\n", -1)) {
            if (line.startsWith("version:")) {
                version = line.substring("version:".length()).trim();
            } else if (line.startsWith("system:")) {
                system = line.substring("system:".length()).trim();
            } else if (line.startsWith("user:")) {
                if (user.length() > 0) {
                    user.append('\n');
                }
                user.append(line.substring("user:".length()).trim());
            } else if (user.length() > 0 && !line.isBlank()) {
                user.append('\n').append(line);
            }
        }
        if (version == null || system == null || user.isEmpty()) {
            throw new IllegalStateException("提示模板缺 version / system / user 段");
        }
        return new MergePromptTemplate(version, system, user.toString());
    }

    public String version() {
        return version;
    }

    public String systemPrompt() {
        return systemPrompt;
    }

    /** 渲染用户提示：只填去标识后的属性值与模板版本。 */
    public String render(MergeRequest request) {
        String rendered = userTemplate
                .replace("{{REPORT_ATTRS}}", Deidentifier.attributesOnly(request.reportText()))
                .replace("{{AI_ATTRS}}", Deidentifier.attributesOnly(request.aiText()))
                .replace("{{TEMPLATE_VERSION}}", version);
        if (Deidentifier.containsPatientIdentifier(rendered)) {
            throw new IllegalStateException("提示模板渲染后含患者标识，拒绝发送模型");
        }
        return rendered;
    }
}
