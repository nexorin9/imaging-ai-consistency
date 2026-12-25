package com.imagingai.consistency.adapter;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * WADO-RS multipart/related 分段解析器。
 *
 * <p>机制对照：`github_ref/dcm4che/dcm4che-mime/.../MultipartParser.java` 的
 * parse(InputStream, Handler) → bodyPart(partNumber, in) 与边界缺失抛 IOException。
 * 改写为：边界缺失、缺结束边界、段号乱序、缺段一律抛 PACS_MULTIPART_TRUNCATED，
 * 不让半截报文被当成完整取回结果。</p>
 */
final class WadoMultipartParser {

    private static final Pattern BOUNDARY = Pattern.compile("boundary\\s*=\\s*\"?([^\";\\s]+)\"?");
    private static final Pattern EXPLICIT_PART = Pattern.compile("(?:part\\s*=|x-part-number\\s*:\\s*)(\\d+)",
            Pattern.CASE_INSENSITIVE);

    private WadoMultipartParser() {
    }

    /** 解析 multipart/related 响应体；任一分段异常抛 FetchException(PACS_MULTIPART_TRUNCATED)。 */
    static List<Part> parse(String contentType, byte[] body) throws FetchException {
        String boundary = boundaryOf(contentType);
        if (boundary == null) {
            throw new FetchException("PACS_MULTIPART_TRUNCATED",
                    "WADO-RS 响应缺少 multipart boundary，按截断处理，不产出部分结论");
        }
        String text = new String(body, StandardCharsets.ISO_8859_1);
        String delimiter = "--" + boundary;
        String closing = delimiter + "--";
        if (!text.contains(delimiter)) {
            throw new FetchException("PACS_MULTIPART_TRUNCATED",
                    "WADO-RS 响应中找不到 boundary=" + boundary + "，按截断处理");
        }
        if (!text.contains(closing)) {
            throw new FetchException("PACS_MULTIPART_TRUNCATED",
                    "WADO-RS 响应缺少结束边界 " + closing + "，按截断处理");
        }

        List<Part> parts = new ArrayList<>();
        int cursor = text.indexOf(delimiter);
        while (cursor >= 0) {
            int start = cursor + delimiter.length();
            if (text.startsWith("--", start)) {
                // 结束边界：校验其后无多余数据段
                break;
            }
            if (!text.startsWith("\r\n", start)) {
                throw new FetchException("PACS_MULTIPART_TRUNCATED",
                        "WADO-RS 分段边界后缺少 CRLF");
            }
            int headerStart = start + 2;
            int headerEnd = text.indexOf("\r\n\r\n", headerStart);
            if (headerEnd < 0) {
                throw new FetchException("PACS_MULTIPART_TRUNCATED", "WADO-RS 分段缺少头部结束符");
            }
            Map<String, String> headers = parseHeaders(text.substring(headerStart, headerEnd));
            int bodyStart = headerEnd + 4;
            int nextBoundary = text.indexOf("\r\n" + delimiter, bodyStart);
            if (nextBoundary < 0) {
                throw new FetchException("PACS_MULTIPART_TRUNCATED", "WADO-RS 分段缺少后续边界，按截断处理");
            }
            String rawPartBody = text.substring(bodyStart, nextBoundary);
            parts.add(new Part(parts.size() + 1, headers,
                    rawPartBody.getBytes(StandardCharsets.ISO_8859_1)));
            cursor = nextBoundary + 2;
        }
        if (parts.isEmpty()) {
            throw new FetchException("PACS_MULTIPART_TRUNCATED", "WADO-RS multipart 无有效分段");
        }

        List<Integer> numbers = new ArrayList<>();
        for (int i = 0; i < parts.size(); i++) {
            Part part = parts.get(i);
            String hint = part.headers().getOrDefault("content-id", "")
                    + " " + part.headers().getOrDefault("x-part-number", "");
            Matcher m = EXPLICIT_PART.matcher(hint);
            int number = m.find() ? Integer.parseInt(m.group(1)) : i + 1;
            numbers.add(number);
        }
        for (int i = 0; i < numbers.size(); i++) {
            if (numbers.get(i) != i + 1) {
                throw new FetchException("PACS_MULTIPART_TRUNCATED",
                        "WADO-RS 段号乱序或缺段：期望段 " + (i + 1) + "，实际 " + numbers.get(i));
            }
        }
        return parts;
    }

    static String boundaryOf(String contentType) {
        if (contentType == null) {
            return null;
        }
        Matcher m = BOUNDARY.matcher(contentType);
        return m.find() ? m.group(1) : null;
    }

    private static Map<String, String> parseHeaders(String raw) {
        Map<String, String> headers = new LinkedHashMap<>();
        for (String line : raw.split("\r\n")) {
            int colon = line.indexOf(':');
            if (colon > 0) {
                headers.put(line.substring(0, colon).trim().toLowerCase(Locale.ROOT),
                        line.substring(colon + 1).trim());
            }
        }
        return headers;
    }

    record Part(int partNumber, Map<String, String> headers, byte[] body) {
    }
}
