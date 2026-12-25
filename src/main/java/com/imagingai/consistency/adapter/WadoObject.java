package com.imagingai.consistency.adapter;

import com.imagingai.consistency.attrtree.Attributes;

/** WADO-RS 取回的一个 DICOM 对象：已解析到同一棵属性树，并按 SOPInstanceUID 归位。 */
public record WadoObject(int partNumber, String sopInstanceUid, Attributes attributes, boolean sr) {
}
