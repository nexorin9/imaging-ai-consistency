/* 由 im/RealPayloadFixtureTest 从真实样例跑出的结论生成，不含患者可识别明细。 */
window.REAL_PAYLOADS = {
  "assessment" : {
    "msg_type" : "interactive",
    "card" : {
      "header" : {
        "template" : "neutral",
        "title" : {
          "tag" : "plain_text",
          "content" : "影像 AI 一致性评估（草稿，待人工确认）"
        },
        "subtitle" : {
          "tag" : "plain_text",
          "content" : "批次号 demo · 模型 CT 肺结节 AI v3.2"
        }
      },
      "elements" : [ {
        "tag" : "column_set",
        "columns" : [ {
          "tag" : "column",
          "elements" : [ {
            "tag" : "markdown",
            "content" : "**一致**\n3",
            "icon" : "ic-check-circle",
            "verdict_class" : "v-consistent"
          } ]
        }, {
          "tag" : "column",
          "elements" : [ {
            "tag" : "markdown",
            "content" : "**部分一致**\n1",
            "icon" : "ic-alert-circle",
            "verdict_class" : "v-partial"
          } ]
        }, {
          "tag" : "column",
          "elements" : [ {
            "tag" : "markdown",
            "content" : "**不一致**\n0",
            "icon" : "ic-x-circle",
            "verdict_class" : "v-inconsistent"
          } ]
        }, {
          "tag" : "column",
          "elements" : [ {
            "tag" : "markdown",
            "content" : "**需人工判定**\n1",
            "icon" : "ic-clipboard",
            "verdict_class" : "v-manual"
          } ]
        }, {
          "tag" : "column",
          "elements" : [ {
            "tag" : "markdown",
            "content" : "**单列**\n1",
            "icon" : "ic-arrow-left-right",
            "verdict_class" : "v-unlisted"
          } ]
        } ]
      }, {
        "tag" : "div",
        "text" : {
          "tag" : "markdown",
          "content" : "【部分一致】检查 EXAM-0002 · 差异字段：尺寸\nAI 说什么：EXAM-0002,v3.2,<EXAMPLE_LOT>,右肺下叶,13.6,mm,1（vendor-ai-annotations-GB18030.csv 第 5 行）\n报告写什么：右肺下叶见结节影，最大径约 12mm（report-findings.txt 第 6 行）\n依据：DIMENSION_MISMATCH"
        },
        "verdict_class" : "v-partial",
        "icon" : "ic-alert-circle"
      }, {
        "tag" : "div",
        "text" : {
          "tag" : "markdown",
          "content" : "【需人工判定】检查 EXAM-0005 · 差异字段：部位\nAI 说什么：\n报告写什么：左肺下叶见磨玻璃结节影，最大径约 5mm。（report-findings.txt 第 12 行）\n依据：AI_ANNOTATION_ABSENT"
        },
        "verdict_class" : "v-manual",
        "icon" : "ic-clipboard"
      }, {
        "tag" : "div",
        "text" : {
          "tag" : "markdown",
          "content" : "【单列-报告未提及】检查 EXAM-0004 · 差异字段：无直接差异\nAI 说什么：EXAM-0004,v3.2,<EXAMPLE_LOT>,右肺中叶,5.0,mm,1（vendor-ai-annotations-GB18030.csv 第 8 行）\n报告写什么：\n依据：REPORT_NOT_MENTIONED"
        },
        "verdict_class" : "v-unlisted",
        "icon" : "ic-arrow-left-right"
      }, {
        "tag" : "action",
        "actions" : [ {
          "tag" : "button",
          "text" : "确认",
          "value" : "CONFIRM|V-2|EXAM-0002",
          "action_type" : "CONFIRM",
          "exam_no" : "EXAM-0002"
        }, {
          "tag" : "button",
          "text" : "改判",
          "value" : "AMEND|V-2|EXAM-0002",
          "action_type" : "AMEND",
          "exam_no" : "EXAM-0002"
        }, {
          "tag" : "button",
          "text" : "确认",
          "value" : "CONFIRM|V-5|EXAM-0005",
          "action_type" : "CONFIRM",
          "exam_no" : "EXAM-0005"
        }, {
          "tag" : "button",
          "text" : "改判",
          "value" : "AMEND|V-5|EXAM-0005",
          "action_type" : "AMEND",
          "exam_no" : "EXAM-0005"
        }, {
          "tag" : "button",
          "text" : "确认",
          "value" : "CONFIRM|V-6|EXAM-0004",
          "action_type" : "CONFIRM",
          "exam_no" : "EXAM-0004"
        }, {
          "tag" : "button",
          "text" : "改判",
          "value" : "AMEND|V-6|EXAM-0004",
          "action_type" : "AMEND",
          "exam_no" : "EXAM-0004"
        }, {
          "tag" : "button",
          "text" : "确认本批一致项",
          "value" : "BATCH_CONFIRM|demo|",
          "action_type" : "BATCH_CONFIRM"
        }, {
          "tag" : "button",
          "text" : "下载评估表",
          "value" : "DOWNLOAD|demo|",
          "action_type" : "DOWNLOAD"
        } ]
      } ]
    },
    "content" : {
      "batch_id" : "demo",
      "model_name" : "CT 肺结节 AI",
      "model_version" : "v3.2",
      "planned_exams" : 120,
      "verdict_rows" : 6,
      "draft" : true,
      "rejected" : 0,
      "total_discrepancies" : 3,
      "notice" : "",
      "counts" : [ {
        "key" : "consistent",
        "label" : "一致",
        "value" : 3,
        "icon" : "ic-check-circle",
        "verdict_class" : "v-consistent"
      }, {
        "key" : "partial",
        "label" : "部分一致",
        "value" : 1,
        "icon" : "ic-alert-circle",
        "verdict_class" : "v-partial"
      }, {
        "key" : "inconsistent",
        "label" : "不一致",
        "value" : 0,
        "icon" : "ic-x-circle",
        "verdict_class" : "v-inconsistent"
      }, {
        "key" : "manual",
        "label" : "需人工判定",
        "value" : 1,
        "icon" : "ic-clipboard",
        "verdict_class" : "v-manual"
      }, {
        "key" : "unlisted",
        "label" : "单列",
        "value" : 1,
        "icon" : "ic-arrow-left-right",
        "verdict_class" : "v-unlisted"
      } ],
      "discrepancies" : [ {
        "verdict_id" : "V-2",
        "exam_no" : "EXAM-0002",
        "verdict" : "部分一致",
        "verdict_class" : "v-partial",
        "icon" : "ic-alert-circle",
        "diff_fields" : [ "尺寸" ],
        "ai_evidence" : "EXAM-0002,v3.2,<EXAMPLE_LOT>,右肺下叶,13.6,mm,1",
        "ai_source" : "vendor-ai-annotations-GB18030.csv",
        "ai_line" : 5,
        "report_evidence" : "右肺下叶见结节影，最大径约 12mm",
        "report_source" : "report-findings.txt",
        "report_line" : 6,
        "reason_code" : "DIMENSION_MISMATCH"
      }, {
        "verdict_id" : "V-5",
        "exam_no" : "EXAM-0005",
        "verdict" : "需人工判定",
        "verdict_class" : "v-manual",
        "icon" : "ic-clipboard",
        "diff_fields" : [ "部位" ],
        "ai_evidence" : "",
        "ai_source" : null,
        "report_evidence" : "左肺下叶见磨玻璃结节影，最大径约 5mm。",
        "report_source" : "report-findings.txt",
        "report_line" : 12,
        "reason_code" : "AI_ANNOTATION_ABSENT"
      }, {
        "verdict_id" : "V-6",
        "exam_no" : "EXAM-0004",
        "verdict" : "单列-报告未提及",
        "verdict_class" : "v-unlisted",
        "icon" : "ic-arrow-left-right",
        "diff_fields" : [ ],
        "ai_evidence" : "EXAM-0004,v3.2,<EXAMPLE_LOT>,右肺中叶,5.0,mm,1",
        "ai_source" : "vendor-ai-annotations-GB18030.csv",
        "ai_line" : 8,
        "report_evidence" : "",
        "report_source" : null,
        "reason_code" : "REPORT_NOT_MENTIONED"
      } ],
      "buttons" : [ {
        "label" : "确认",
        "value" : "CONFIRM|V-2|EXAM-0002",
        "kind" : "CONFIRM",
        "verdict_id" : "V-2",
        "exam_no" : "EXAM-0002"
      }, {
        "label" : "改判",
        "value" : "AMEND|V-2|EXAM-0002",
        "kind" : "AMEND",
        "verdict_id" : "V-2",
        "exam_no" : "EXAM-0002"
      }, {
        "label" : "确认",
        "value" : "CONFIRM|V-5|EXAM-0005",
        "kind" : "CONFIRM",
        "verdict_id" : "V-5",
        "exam_no" : "EXAM-0005"
      }, {
        "label" : "改判",
        "value" : "AMEND|V-5|EXAM-0005",
        "kind" : "AMEND",
        "verdict_id" : "V-5",
        "exam_no" : "EXAM-0005"
      }, {
        "label" : "确认",
        "value" : "CONFIRM|V-6|EXAM-0004",
        "kind" : "CONFIRM",
        "verdict_id" : "V-6",
        "exam_no" : "EXAM-0004"
      }, {
        "label" : "改判",
        "value" : "AMEND|V-6|EXAM-0004",
        "kind" : "AMEND",
        "verdict_id" : "V-6",
        "exam_no" : "EXAM-0004"
      }, {
        "label" : "确认本批一致项",
        "value" : "BATCH_CONFIRM|demo|",
        "kind" : "BATCH_CONFIRM"
      }, {
        "label" : "下载评估表",
        "value" : "DOWNLOAD|demo|",
        "kind" : "DOWNLOAD"
      } ]
    }
  },
  "instruction" : {
    "msg_type" : "interactive",
    "card" : {
      "header" : {
        "template" : "neutral",
        "title" : {
          "tag" : "plain_text",
          "content" : "请确认这批抽查范围"
        },
        "subtitle" : {
          "tag" : "plain_text",
          "content" : "批次号 B-2026-12-24-A1B2C3 · 请确认后开始取数"
        }
      },
      "elements" : [ {
        "tag" : "action",
        "actions" : [ {
          "tag" : "button",
          "text" : "确认下达",
          "value" : "CONFIRM_BATCH|B-2026-12-24-A1B2C3|",
          "action_type" : "CONFIRM_BATCH"
        } ]
      }, {
        "tag" : "action",
        "actions" : [ {
          "tag" : "button",
          "text" : "取消",
          "value" : "CANCEL|B-2026-12-24-A1B2C3|",
          "action_type" : "CANCEL"
        } ]
      } ]
    },
    "content" : {
      "variant" : "INSTRUCTION",
      "batch_id" : "B-2026-12-24-A1B2C3",
      "model_name" : "CT 肺结节 AI",
      "model_version" : "v3.2",
      "planned_exams" : 120,
      "scope_summary" : "右下肺、左上肺，2026-12-01 至 2026-12-24",
      "body" : "模型：CT 肺结节 AI v3.2；计划抽查 120 例；范围：右下肺、左上肺，2026-12-01 至 2026-12-24。确认无误就开始取数，需要改范围请点取消。",
      "buttons" : [ {
        "label" : "确认下达",
        "value" : "CONFIRM_BATCH|B-2026-12-24-A1B2C3|",
        "kind" : "CONFIRM_BATCH"
      }, {
        "label" : "取消",
        "value" : "CANCEL|B-2026-12-24-A1B2C3|",
        "kind" : "CANCEL"
      } ]
    }
  },
  "daily" : {
    "msg_type" : "interactive",
    "card" : {
      "header" : {
        "template" : "neutral",
        "title" : {
          "tag" : "plain_text",
          "content" : "今天的一致性评估跑批情况"
        },
        "subtitle" : {
          "tag" : "plain_text",
          "content" : "2026-12-24 · 跑批摘要"
        }
      },
      "elements" : [ {
        "tag" : "action",
        "actions" : [ {
          "tag" : "button",
          "text" : "查看待处理",
          "value" : "BATCH_CONFIRM|DAILY-2026-12-24|",
          "action_type" : "BATCH_CONFIRM"
        } ]
      } ]
    },
    "content" : {
      "variant" : "DAILY",
      "date" : "2026-12-24",
      "fetched_rows" : 120,
      "compared" : 116,
      "confirmed" : 100,
      "failed" : 4,
      "degraded" : 2,
      "pending_count" : 16,
      "body" : "取回 120 行，完成对拍 116 例，人工已确认 100 例，失败 4 例，降级 2 例；还有 16 条待处理，请点开评估表逐条复核。",
      "buttons" : [ {
        "label" : "查看待处理",
        "value" : "BATCH_CONFIRM|DAILY-2026-12-24|",
        "kind" : "BATCH_CONFIRM"
      } ]
    }
  },
  "alert" : {
    "msg_type" : "interactive",
    "card" : {
      "header" : {
        "template" : "neutral",
        "title" : {
          "tag" : "plain_text",
          "content" : "这批有一处需要人工处理"
        },
        "subtitle" : {
          "tag" : "plain_text",
          "content" : "批次号 B-2026-12-24-A1B2C3 · PACS_TIMEOUT"
        }
      },
      "elements" : [ {
        "tag" : "action",
        "actions" : [ {
          "tag" : "button",
          "text" : "人工重试",
          "value" : "DOWNLOAD|B-2026-12-24-A1B2C3|",
          "action_type" : "DOWNLOAD"
        } ]
      } ]
    },
    "content" : {
      "variant" : "ALERT",
      "batch_id" : "B-2026-12-24-A1B2C3",
      "error_code" : "PACS_TIMEOUT",
      "affected_count" : 12,
      "owner" : "信息科",
      "advice" : "信息科：检查 PACS 服务与网络连通性，必要时调大 CF_PACS_TIMEOUT_MS；本例标「未取数」，不得拿旧数据顶替",
      "writeback_status" : "未写回",
      "body" : "批次 B-2026-12-24-A1B2C3 出现 PACS_TIMEOUT，影响 12 条；该条未写回。处置：信息科：检查 PACS 服务与网络连通性，必要时调大 CF_PACS_TIMEOUT_MS；本例标「未取数」，不得拿旧数据顶替",
      "buttons" : [ {
        "label" : "人工重试",
        "value" : "DOWNLOAD|B-2026-12-24-A1B2C3|",
        "kind" : "DOWNLOAD"
      } ]
    }
  }
};
