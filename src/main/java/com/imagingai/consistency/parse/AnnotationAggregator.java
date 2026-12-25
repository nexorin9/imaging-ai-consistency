package com.imagingai.consistency.parse;

import com.imagingai.consistency.model.AiAnnotation;
import com.imagingai.consistency.sr.SrContentExtractor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 标注 → 统一 finding（id23）：把厂商清单（CSV/JSON）与 SR 标注两条路都归一到 AiAnnotation。
 *
 * <p>同检查多行聚合：按 examNo + siteCode + modelVersion + deliveryBatch 聚合，
 * quantity <b>累加而非覆盖</b>（厂商常把一次检查的多个病灶拆成多行交付）。
 * 任一行数量不可确定（多发/散在）→ 聚合后仍不可确定，不假装算出确定值。</p>
 */
public final class AnnotationAggregator {

    private AnnotationAggregator() {
    }

    /** 聚合键。 */
    private record Key(String examNo, String siteCode, String siteText,
                       String modelVersion, String deliveryBatch) {
    }

    /** 按 examNo + site + modelVersion + deliveryBatch 聚合，quantity 累加。 */
    public static List<AiAnnotation> aggregate(List<AiAnnotation> rows) {
        Map<Key, AiAnnotation> merged = new LinkedHashMap<>();
        for (AiAnnotation a : rows) {
            Key key = new Key(a.examNo(), a.siteCode(), a.siteText(),
                    a.modelVersion(), a.deliveryBatch());
            AiAnnotation prev = merged.get(key);
            if (prev == null) {
                merged.put(key, a);
                continue;
            }
            int qty = sumQuantity(prev, a);
            boolean indet = prev.quantityIndeterminate() || a.quantityIndeterminate();
            String note = joinNote(prev.note(), a.note());
            merged.put(key, new AiAnnotation(
                    a.examNo(), a.modelVersion(), a.deliveryBatch(),
                    a.siteText(), a.siteCode(), a.siteRecognized(),
                    prev.sizeValue() != null ? prev.sizeValue() : a.sizeValue(),
                    prev.sizeUnit() != null ? prev.sizeUnit() : a.sizeUnit(),
                    indet ? null : qty, indet,
                    prev.rawText() + " | " + a.rawText(),
                    prev.anchor(), note));
        }
        return new ArrayList<>(merged.values());
    }

    private static int sumQuantity(AiAnnotation a, AiAnnotation b) {
        int x = a.quantity() == null ? 0 : a.quantity();
        int y = b.quantity() == null ? 0 : b.quantity();
        return x + y;
    }

    private static String joinNote(String a, String b) {
        if (a == null || a.isBlank()) {
            return b == null ? "" : b;
        }
        if (b == null || b.isBlank()) {
            return a;
        }
        return a + "；" + b;
    }

    /**
     * SR 标注（id19 提取结果）→ 统一 AiAnnotation（第二条路）。
     * 只把「部位 / 尺寸 / 数量」槽的文本转成 finding，其他内容项跳过。
     */
    public static List<AiAnnotation> fromSr(String examNo, String modelVersion, String deliveryBatch,
                                            List<SrContentExtractor.ExtractedItem> items) {
        List<AiAnnotation> out = new ArrayList<>();
        for (SrContentExtractor.ExtractedItem item : items) {
            if (item.slot() == null) {
                continue; // 回退落空的项不产生 finding，但不静默（SrContentExtractor 已计入摘要）
            }
            Double sizeValue = null;
            String sizeUnit = null;
            Integer quantity = null;
            boolean indet = false;
            switch (item.slot()) {
                case "尺寸" -> {
                    sizeValue = item.numericValue();
                    sizeUnit = item.unit();
                }
                case "数量" -> {
                    if (item.numericValue() != null) {
                        quantity = item.numericValue().intValue();
                    } else {
                        indet = true;
                    }
                }
                default -> {
                    // 部位槽：siteText 用文本，siteCode 由下游 SiteSynonyms 归一
                }
            }
            // SR 的测量项可能只有 NumericValue 而没有 TextValue（0040A160 缺席），
            // 不能假设 text 非空；用数值/概念码生成可追溯的原文代理，锚点长度同步跟随。
            String rawText = item.text() != null ? item.text()
                    : item.numericValue() != null ? String.valueOf(item.numericValue())
                    : item.conceptCode() != null ? "concept:" + item.conceptCode()
                    : "SR item";
            out.add(new AiAnnotation(examNo, modelVersion, deliveryBatch,
                    rawText, null, false,
                    sizeValue, sizeUnit, quantity, indet,
                    rawText, new com.imagingai.consistency.model.Anchor("sr", 0, 0, rawText.length()),
                    "SR提取 slot=" + item.slot()));
        }
        return out;
    }
}
