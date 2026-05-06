package com.zhipu.herbreview.ui

/**
 * 「人工复核」列文案：与复核结果表、科主任工作分析明细一致，仅展示报错台裁决摘要。
 */
fun formatErrorInboxColumn(
    decision: String?,
    agreedHerbName: String?,
    reviewerName: String?,
    inboxComment: String?,
    awaiting: Boolean,
): String {
    if (!decision.isNullOrBlank()) {
        val parts = mutableListOf<String>()
        val head = when (decision) {
            "confirm_error" -> "确认识别错误"
            "reject_error" -> "驳回错误"
            "adjust_recognition" -> {
                val n = agreedHerbName?.trim()?.takeIf { it.isNotEmpty() }
                if (n != null) "修正药材名称为「$n」" else "修正药材名称"
            }
            else -> decision
        }
        parts.add(head)
        reviewerName?.takeIf { it.isNotBlank() }?.let { parts.add("处理人：$it") }
        inboxComment?.takeIf { it.isNotBlank() }?.let { parts.add("备注：$it") }
        return parts.joinToString("｜")
    }
    if (awaiting) {
        return "报错台处理中"
    }
    return "—"
}
