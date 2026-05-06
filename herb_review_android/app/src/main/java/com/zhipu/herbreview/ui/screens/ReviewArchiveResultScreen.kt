package com.zhipu.herbreview.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zhipu.herbreview.data.ReviewFlowStepDemo
import com.zhipu.herbreview.network.HerbReviewRemote
import com.zhipu.herbreview.network.toFlowSteps
import com.zhipu.herbreview.ui.formatErrorInboxColumn

private data class ArchiveResultSummary(
    val total: Int,
    val correct: Int,
    val incorrect: Int,
    val needsReview: Int,
    val pending: Int,
)

@Composable
fun ReviewArchiveResultScreen(
    modifier: Modifier = Modifier,
    sessionId: String,
    prescriptionNo: String,
    onBack: () -> Unit,
    onRestartReview: (String) -> Unit,
) {
    var flow by remember(sessionId) { mutableStateOf<List<ReviewFlowStepDemo>>(emptyList()) }
    var loading by remember(sessionId) { mutableStateOf(true) }
    var error by remember(sessionId) { mutableStateOf<String?>(null) }
    var rowFilter by remember(sessionId) { mutableStateOf("all") }

    LaunchedEffect(sessionId) {
        loading = true
        error = null
        try {
            if (!HerbReviewRemote.isConfigured()) {
                throw IllegalStateException("未配置 API，当前仅能查看本机归档摘要")
            }
            HerbReviewRemote.ensureLoggedIn()
            flow = HerbReviewRemote.fetchReviewSession(sessionId).toFlowSteps()
        } catch (e: Exception) {
            flow = emptyList()
            error = e.message ?: e.toString()
        } finally {
            loading = false
        }
    }

    val summary = remember(flow) {
        ArchiveResultSummary(
            total = flow.size,
            correct = flow.count { it.matchStatus == "correct" },
            incorrect = flow.count { it.matchStatus == "incorrect" },
            needsReview = flow.count { it.matchStatus == "needs_review" },
            pending = flow.count { it.matchStatus == "pending" },
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
            Spacer(Modifier.width(4.dp))
            Column(Modifier.weight(1f)) {
                Text("复核结果", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    text = "处方 $prescriptionNo · 会话 ${sessionId.take(8)}…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(10.dp))

        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
        ) {
            Column(Modifier.padding(12.dp)) {
                Text("完整复核情况", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    StatMini("总步骤", summary.total.toString(), Modifier.weight(1f))
                    StatMini("一致", summary.correct.toString(), Modifier.weight(1f))
                    StatMini("不符", summary.incorrect.toString(), Modifier.weight(1f))
                    StatMini("存疑", summary.needsReview.toString(), Modifier.weight(1f))
                    StatMini("待识别", summary.pending.toString(), Modifier.weight(1f))
                }
                if (error != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "明细加载失败：$error",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = rowFilter == "all", onClick = { rowFilter = "all" }, label = { Text("全部 ${flow.size}") })
            FilterChip(
                selected = rowFilter == "issue",
                onClick = { rowFilter = "issue" },
                label = { Text("问题 ${summary.incorrect + summary.needsReview + summary.pending}") },
            )
            FilterChip(selected = rowFilter == "ok", onClick = { rowFilter = "ok" }, label = { Text("一致 ${summary.correct}") })
        }
        Spacer(Modifier.height(8.dp))
        if (loading) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator()
                Spacer(Modifier.width(10.dp))
                Text("加载复核明细…")
            }
        } else {
            val filtered = flow.sortedBy { it.stepIndex }.filter { step ->
                when (rowFilter) {
                    "issue" -> step.matchStatus != "correct"
                    "ok" -> step.matchStatus == "correct"
                    else -> true
                }
            }
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (filtered.isEmpty()) {
                    item {
                        Text(
                            text = "暂无可展示的步骤明细。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    items(filtered) { step ->
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = when (step.matchStatus) {
                                    "correct" -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
                                    "incorrect", "needs_review" -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f)
                                    else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
                                },
                            ),
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "${step.stepIndex}. ${step.herbName}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f),
                                    )
                                    StatusBadge(step.matchStatus)
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "识别：${step.llmRecognizedName ?: "—"}（${matchStatusLabel(step.matchStatus)}）",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                val reviewText = formatResultReviewText(step)
                                if (reviewText != null) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = reviewText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider(Modifier.padding(vertical = 10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = onBack,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text("无误并退出")
            }
            Button(
                onClick = { onRestartReview(sessionId) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text("有误并重新复核")
            }
        }
    }
}

@Composable
private fun StatMini(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun StatusBadge(status: String) {
    val label = matchStatusLabel(status)
    val color = when (status) {
        "correct" -> MaterialTheme.colorScheme.primary
        "incorrect", "needs_review" -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Text(label, style = MaterialTheme.typography.labelSmall, color = color, fontWeight = FontWeight.SemiBold)
}

private fun matchStatusLabel(status: String): String = when (status) {
    "correct" -> "一致"
    "incorrect" -> "不符"
    "needs_review" -> "存疑"
    "pending" -> "待识别"
    else -> status
}

private fun formatResultReviewText(step: ReviewFlowStepDemo): String? {
    if (!step.errorInboxDecision.isNullOrBlank()) {
        return formatErrorInboxColumn(
            decision = step.errorInboxDecision,
            agreedHerbName = step.errorInboxAgreedHerbName,
            reviewerName = step.errorInboxReviewerName,
            inboxComment = step.errorInboxComment,
            awaiting = step.errorInboxAwaiting,
        )
    }
    if (!step.reviewDecision.isNullOrBlank()) {
        return buildString {
            append("人工复核：")
            append(step.reviewDecision)
            step.reviewAgreedHerbName?.takeIf { it.isNotBlank() }?.let { append(" · $it") }
            step.reviewerName?.takeIf { it.isNotBlank() }?.let { append(" · $it") }
            step.reviewComment?.takeIf { it.isNotBlank() }?.let { append(" · $it") }
        }
    }
    return step.reviewComment?.takeIf { it.isNotBlank() }
}
