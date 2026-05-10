package com.zhipu.herbreview.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.zhipu.herbreview.BuildConfig
import com.zhipu.herbreview.data.ReviewFlowDemoData
import com.zhipu.herbreview.data.ReviewFlowStepDemo
import com.zhipu.herbreview.data.ReviewPresetPrescriptionDemo
import com.zhipu.herbreview.data.local.ReviewCompletionRepository
import com.zhipu.herbreview.model.PharmacistSession
import com.zhipu.herbreview.ui.ErrorReportStepImage
import com.zhipu.herbreview.ui.theme.HerbReviewTheme
import com.zhipu.herbreview.ui.integration.IntegrationOutcome
import com.zhipu.herbreview.ui.formatErrorInboxColumn
import androidx.compose.foundation.interaction.MutableInteractionSource
import com.zhipu.herbreview.ui.ImeShowWhenFocusedSideEffect
import com.zhipu.herbreview.network.HerbReviewRemote
import com.zhipu.herbreview.network.toFlowSteps
import com.zhipu.herbreview.network.toPresetDemo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import retrofit2.HttpException
import java.util.Base64

/**
 * 复核主流程：1 选处方 → 2 按清单顺序「相册选图或相机拍照」上传识别 → 3 结果表。
 */
@Composable
fun ReviewHomeScreen(
    modifier: Modifier = Modifier,
    session: PharmacistSession,
    resumeSessionId: String? = null,
    onResumeSessionConsumed: () -> Unit = {},
    /** Restart from archived result by session id. */
    pendingRestartSessionId: String? = null,
    onPendingRestartSessionConsumed: () -> Unit = {},
    /** From workbench search; <= 0 means none. */
    pendingStartPrescriptionId: Int = -1,
    onPendingStartPrescriptionConsumed: () -> Unit = {},
    onExitReview: () -> Unit = {},
) {
    var phase by rememberSaveable { mutableIntStateOf(1) }
    var capturedCount by rememberSaveable { mutableIntStateOf(0) }

    val scope = rememberCoroutineScope()
    val appContext = LocalContext.current.applicationContext
    val apiConfigured = HerbReviewRemote.isConfigured()
    var apiBootDone by remember { mutableStateOf(!apiConfigured) }
    /** 仅「登录 + 拉处方」阶段失败；与创建会话错误分离，便于分步可视化 */
    var bootFailure by remember { mutableStateOf<String?>(null) }
    var remoteRx by remember { mutableStateOf<ReviewPresetPrescriptionDemo?>(null) }
    var remoteRxId by remember { mutableStateOf<Int?>(null) }
    var remoteSessionId by remember { mutableStateOf<String?>(null) }
    /** 正常完成/打回等结束时为 true，避免再 PATCH 挂起已结束的会话。 */
    var reviewSessionFinishedCleanly by remember { mutableStateOf(false) }
    /** 完成并归档等协程执行中：禁止 dispose 时误 PATCH 为切换挂起（否则会把已 completed 又打回 draft）。 */
    var reviewArchiveInFlight by remember { mutableStateOf(false) }
    var remoteFlow by remember { mutableStateOf<List<ReviewFlowStepDemo>?>(null) }

    val sidTracked by rememberUpdatedState(remoteSessionId)
    val finishedTracked by rememberUpdatedState(reviewSessionFinishedCleanly)
    val archiveInFlightTracked by rememberUpdatedState(reviewArchiveInFlight)
    val apiTracked by rememberUpdatedState(apiConfigured)

    fun postNavAbandonSuspendNow() {
        val sid = remoteSessionId ?: return
        if (!apiConfigured || reviewSessionFinishedCleanly || reviewArchiveInFlight) return
        GlobalScope.launch(Dispatchers.IO) {
            try {
                HerbReviewRemote.ensureLoggedIn()
                HerbReviewRemote.suspendSessionNavAbandon(sid)
            } catch (_: Exception) {
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            val sid = sidTracked
            if (!apiTracked || sid.isNullOrBlank() || finishedTracked || archiveInFlightTracked) return@onDispose
            GlobalScope.launch(Dispatchers.IO) {
                try {
                    HerbReviewRemote.ensureLoggedIn()
                    HerbReviewRemote.suspendSessionNavAbandon(sid)
                } catch (_: Exception) {
                }
            }
        }
    }

    var stepLogin by remember {
        mutableStateOf<IntegrationOutcome>(
            if (apiConfigured) IntegrationOutcome.Waiting else IntegrationOutcome.NotApplicable,
        )
    }
    var stepRx by remember {
        mutableStateOf<IntegrationOutcome>(
            if (apiConfigured) IntegrationOutcome.Waiting else IntegrationOutcome.NotApplicable,
        )
    }
    var stepSession by remember {
        mutableStateOf<IntegrationOutcome>(
            if (apiConfigured) IntegrationOutcome.Waiting else IntegrationOutcome.NotApplicable,
        )
    }
    var stepFinalize by remember {
        mutableStateOf<IntegrationOutcome>(
            if (apiConfigured) IntegrationOutcome.Waiting else IntegrationOutcome.NotApplicable,
        )
    }
    var captureRecognitionTip by remember { mutableStateOf<String?>(null) }
    var captureSubmitting by remember { mutableStateOf(false) }
    /** 第 2 步待上传的图像（相册或相机），识别成功后在协程内清空。 */
    var capturePickBase64 by remember { mutableStateOf<String?>(null) }
    var capturePickLabel by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(phase) {
        if (phase != 2) {
            capturePickBase64 = null
            capturePickLabel = null
        }
    }

    LaunchedEffect(HerbReviewRemote.resolvedApiOrigin()) {
        if (!apiConfigured) {
            apiBootDone = true
            bootFailure = null
            return@LaunchedEffect
        }
        bootFailure = null
        stepLogin = IntegrationOutcome.Working
        try {
            HerbReviewRemote.ensureLoggedIn()
            stepLogin = IntegrationOutcome.Ok("已登录")
        } catch (e: Exception) {
            val msg = e.message ?: e.toString()
            stepLogin = IntegrationOutcome.Fail(msg)
            stepRx = IntegrationOutcome.Fail("未执行（登录失败）")
            stepSession = IntegrationOutcome.Fail("未创建（登录失败）")
            stepFinalize = IntegrationOutcome.Fail("未完成（登录失败）")
            bootFailure = msg
            remoteRx = null
            remoteRxId = null
            apiBootDone = true
            return@LaunchedEffect
        }
        stepRx = IntegrationOutcome.Working
        try {
            val dto = HerbReviewRemote.fetchPresetPrescription()
            remoteRxId = dto.id
            remoteRx = dto.toPresetDemo()
            stepRx = IntegrationOutcome.Ok("处方 ${dto.prescriptionNo}（${dto.items.size} 味）")
            bootFailure = null
        } catch (e: Exception) {
            val msg = e.message ?: e.toString()
            stepRx = IntegrationOutcome.Fail(msg)
            stepSession = IntegrationOutcome.Fail("未创建（处方未加载）")
            stepFinalize = IntegrationOutcome.Fail("未完成（处方未加载）")
            bootFailure = msg
            remoteRx = null
            remoteRxId = null
        } finally {
            apiBootDone = true
        }
    }

    LaunchedEffect(resumeSessionId) {
        if (resumeSessionId.isNullOrBlank()) return@LaunchedEffect
        if (!apiConfigured) {
            stepSession = IntegrationOutcome.Fail("无法继续历史会话：未配置 API")
            onResumeSessionConsumed()
            return@LaunchedEffect
        }
        try {
            HerbReviewRemote.ensureLoggedIn()
            val s = HerbReviewRemote.fetchReviewSession(resumeSessionId)
            val rx = HerbReviewRemote.fetchPrescriptionById(s.prescriptionId)
            remoteRxId = s.prescriptionId
            remoteRx = rx.toPresetDemo()
            remoteSessionId = s.id
            reviewSessionFinishedCleanly = false
            remoteFlow = s.toFlowSteps()
            val flowList = remoteFlow ?: emptyList()
            val isRecheckSession = s.notes.orEmpty().contains("parent_session_id=")
            stepSession = IntegrationOutcome.Ok(
                buildString {
                    append("已加载历史会话 ${s.id.take(8)}…")
                    if (isRecheckSession) append("（返工：从顺序拍照继续）")
                },
            )
            stepFinalize = when (s.status) {
                "completed" -> IntegrationOutcome.Ok("历史会话状态=completed")
                else -> IntegrationOutcome.Waiting
            }
            if (isRecheckSession) {
                capturedCount = flowList.count { it.matchStatus == "correct" }
                phase = 2
            } else {
                capturedCount = flowList.count { it.matchStatus != "pending" }
                phase = 3
            }
        } catch (e: Exception) {
            stepSession = IntegrationOutcome.Fail("加载历史会话失败：${e.message ?: e}")
        } finally {
            onResumeSessionConsumed()
        }
    }

    LaunchedEffect(pendingStartPrescriptionId, apiBootDone, apiConfigured) {
        if (pendingStartPrescriptionId <= 0) return@LaunchedEffect
        if (!apiConfigured) {
            onPendingStartPrescriptionConsumed()
            return@LaunchedEffect
        }
        if (!apiBootDone) return@LaunchedEffect
        try {
            HerbReviewRemote.ensureLoggedIn()
            val dto = HerbReviewRemote.fetchPrescriptionById(pendingStartPrescriptionId)
            remoteRxId = dto.id
            remoteRx = dto.toPresetDemo()
            remoteSessionId = null
            remoteFlow = null
            phase = 1
            capturedCount = 0
            bootFailure = null
            stepRx = IntegrationOutcome.Ok("处方 ${dto.prescriptionNo}（${dto.items.size} 味）")
            stepSession = IntegrationOutcome.Waiting
            stepFinalize = IntegrationOutcome.Waiting
        } catch (e: Exception) {
            val msg = e.message ?: e.toString()
            stepRx = IntegrationOutcome.Fail("加载搜索处方失败：$msg")
        } finally {
            onPendingStartPrescriptionConsumed()
        }
    }

    LaunchedEffect(pendingRestartSessionId, apiBootDone, apiConfigured) {
        if (pendingRestartSessionId.isNullOrBlank()) return@LaunchedEffect
        if (!apiConfigured) {
            onPendingRestartSessionConsumed()
            return@LaunchedEffect
        }
        if (!apiBootDone) return@LaunchedEffect
        try {
            HerbReviewRemote.ensureLoggedIn()
            val s = HerbReviewRemote.fetchReviewSession(pendingRestartSessionId)
            val dto = HerbReviewRemote.fetchPrescriptionById(s.prescriptionId)
            remoteRxId = dto.id
            remoteRx = dto.toPresetDemo()
            remoteSessionId = null
            remoteFlow = null
            phase = 1
            capturedCount = 0
            bootFailure = null
            stepRx = IntegrationOutcome.Ok(
                "处方 ${dto.prescriptionNo}（${dto.items.size} 味）",
            )
            stepSession = IntegrationOutcome.Waiting
            stepFinalize = IntegrationOutcome.Waiting
        } catch (e: Exception) {
            val msg = e.message ?: e.toString()
            stepRx = IntegrationOutcome.Fail("从历史结果发起复核失败：$msg")
        } finally {
            onPendingRestartSessionConsumed()
        }
    }

    val useRemoteRx = remoteRx != null && bootFailure == null
    val rx = if (useRemoteRx) remoteRx!! else ReviewFlowDemoData.presetPrescription
    val demoFlow = ReviewFlowDemoData.simulatedRecognitionFlow
    val flow = if (apiConfigured) {
        remoteFlow ?: emptyList()
    } else {
        remoteFlow ?: demoFlow
    }
    val lines = rx.lines
    val captureHerbNames = if (remoteFlow.isNullOrEmpty()) {
        lines.map { it.herbName }
    } else {
        remoteFlow!!.sortedBy { it.stepIndex }.map { it.herbName }
    }
    val captureTotal = captureHerbNames.size

    val rootScroll = rememberScrollState()
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rootScroll),
    ) {
        Text("复核（顺序识图）", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        if (apiConfigured && !apiBootDone) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text("正在拉取处方…", style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(8.dp))
        }
        Text(
            text = "按步骤选定处方后，依次为每味药材拍照或从相册选图并完成识别。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        ReviewPhaseStepIndicator(phase = phase)
        Spacer(Modifier.height(14.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
        ) {
            Column(Modifier.padding(16.dp)) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(Modifier.height(10.dp))
                when (phase) {
                    1 -> PhaseSelectPrescription(
                        modifier = Modifier.fillMaxWidth(),
                        rx = rx,
                        bootFailure = bootFailure,
                        apiConfigured = apiConfigured,
                        confirmEnabled = apiConfigured && apiBootDone && remoteRxId != null && bootFailure == null,
                        onConfirm = {
                            if (!apiConfigured || remoteRxId == null || bootFailure != null) return@PhaseSelectPrescription
                            scope.launch {
                                stepSession = IntegrationOutcome.Working
                                try {
                                    HerbReviewRemote.ensureLoggedIn()
                                    val created = HerbReviewRemote.createReviewSession(remoteRxId!!)
                                    remoteSessionId = created.id
                                    reviewSessionFinishedCleanly = false
                                    remoteFlow = created.toFlowSteps()
                                    stepFinalize = IntegrationOutcome.Waiting
                                    stepSession = IntegrationOutcome.Ok(
                                        "已创建复核会话（${created.steps.size} 步）",
                                    )
                                    phase = 2
                                    capturedCount = 0
                                } catch (e: Exception) {
                                    val msg = e.message ?: e.toString()
                                    stepSession = IntegrationOutcome.Fail(msg)
                                }
                            }
                        },
                    )
                    2 -> PhaseCapture(
                        herbNames = captureHerbNames,
                        capturedCount = capturedCount,
                        apiConfigured = apiConfigured,
                        sessionId = remoteSessionId,
                        orderedRemoteFlow = remoteFlow,
                        canSubmitErrorReport = session.canSubmitErrorReport,
                        recognitionTip = captureRecognitionTip,
                        isCapturing = captureSubmitting,
                        selectedImageBase64 = capturePickBase64,
                        selectedImageLabel = capturePickLabel,
                        onSelectedImageChange = { b64, label ->
                            capturePickBase64 = b64
                            capturePickLabel = label
                        },
                        onRefreshSession = {
                            if (remoteSessionId != null && apiConfigured) {
                                HerbReviewRemote.ensureLoggedIn()
                                remoteFlow = HerbReviewRemote.fetchReviewSession(remoteSessionId!!).toFlowSteps()
                            }
                        },
                        onCaptureOne = { imageBase64 ->
                            if (captureSubmitting) return@PhaseCapture
                            if (capturedCount >= captureTotal) return@PhaseCapture
                            if (!apiConfigured || remoteSessionId == null || remoteFlow == null) {
                                captureRecognitionTip = "未配置 API 或会话未就绪，请返回第 1 步。"
                                return@PhaseCapture
                            }
                            if (imageBase64.isNullOrBlank()) {
                                captureRecognitionTip = "请先「从相册选图」或「相机拍照」，再点「识别并提交本味」。"
                                return@PhaseCapture
                            }
                            val currentIdx = capturedCount + 1
                            val expected = captureHerbNames.getOrNull(capturedCount)
                            val sid = remoteSessionId!!
                            captureSubmitting = true
                            scope.launch {
                                var shouldAdvance = false
                                try {
                                    HerbReviewRemote.ensureLoggedIn()
                                    val full = HerbReviewRemote.fetchReviewSession(sid)
                                    val target = full.steps.firstOrNull { it.stepIndex == currentIdx }
                                    if (target != null) {
                                        val rec = HerbReviewRemote.recognizeHerbByImage(
                                            sessionId = sid,
                                            stepId = target.id,
                                            expectedHerbName = expected,
                                            imageBase64 = imageBase64,
                                        )
                                        captureRecognitionTip = buildString {
                                            append("识别：")
                                            append(rec.recognizedName ?: "未命中")
                                            val orig = rec.originalName?.trim().orEmpty()
                                            if (orig.isNotEmpty() && orig != rec.recognizedName) {
                                                append("（百度：$orig）")
                                            }
                                            rec.confidence?.let { append(" 置信度 ${"%.2f".format(it)}") }
                                        }
                                        val refreshed = HerbReviewRemote.fetchReviewSession(sid)
                                        remoteFlow = refreshed.toFlowSteps()
                                        shouldAdvance = true
                                    } else {
                                        captureRecognitionTip = "未找到步骤 $currentIdx，请下拉刷新会话。"
                                    }
                                } catch (e: Exception) {
                                    val msg = e.message ?: e.javaClass.simpleName
                                    val timeoutLike =
                                        msg.contains("timeout", ignoreCase = true) ||
                                            msg.contains("timed out", ignoreCase = true)
                                    captureRecognitionTip = if (timeoutLike) {
                                        "识别超时：网络较慢或服务响应慢，请重试当前步骤。"
                                    } else {
                                        "识别失败：$msg"
                                    }
                                } finally {
                                    if (shouldAdvance && capturedCount < captureTotal) {
                                        capturedCount += 1
                                        capturePickBase64 = null
                                        capturePickLabel = null
                                    }
                                    captureSubmitting = false
                                }
                            }
                        },
                        onUndoOne = {
                            captureRecognitionTip = null
                            capturePickBase64 = null
                            capturePickLabel = null
                            if (capturedCount > 0) {
                                if (apiConfigured && remoteSessionId != null && remoteFlow != null) {
                                    val undoIdx = capturedCount
                                    scope.launch {
                                        try {
                                            HerbReviewRemote.ensureLoggedIn()
                                            val full = HerbReviewRemote.fetchReviewSession(remoteSessionId!!)
                                            val target = full.steps.firstOrNull { it.stepIndex == undoIdx }
                                            if (target != null) {
                                                HerbReviewRemote.patchReviewStepUndoCapture(
                                                    sessionId = remoteSessionId!!,
                                                    stepId = target.id,
                                                )
                                                val refreshed = HerbReviewRemote.fetchReviewSession(remoteSessionId!!)
                                                remoteFlow = refreshed.toFlowSteps()
                                            }
                                        } catch (_: Exception) {
                                            // 回退失败时仍允许本地回退，避免流程卡住。
                                        } finally {
                                            if (capturedCount > 0) capturedCount -= 1
                                        }
                                    }
                                } else {
                                    capturedCount -= 1
                                }
                            }
                        },
                        onNext = {
                            captureRecognitionTip = null
                            if (capturedCount >= captureTotal) {
                                if (apiConfigured && remoteSessionId != null) {
                                    scope.launch {
                                        reviewArchiveInFlight = true
                                        stepFinalize = IntegrationOutcome.Working
                                        try {
                                            HerbReviewRemote.ensureLoggedIn()
                                            val fin = HerbReviewRemote.completeReviewSession(remoteSessionId!!)
                                            reviewSessionFinishedCleanly = true
                                            stepFinalize = IntegrationOutcome.Ok("会话 ${fin.id} 状态=${fin.status}")
                                        } catch (e: Exception) {
                                            stepFinalize = IntegrationOutcome.Fail(e.message ?: e.toString())
                                        } finally {
                                            phase = 3
                                            reviewArchiveInFlight = false
                                        }
                                    }
                                } else {
                                    if (apiConfigured) {
                                        stepFinalize = IntegrationOutcome.NotApplicable
                                    }
                                    phase = 3
                                }
                            }
                        },
                    )
                    else -> PhaseResultTable(
                        flow = flow,
                        sessionId = remoteSessionId,
                        apiConfigured = apiConfigured,
                        canSubmitErrorReport = session.canSubmitErrorReport,
                        finalizeOutcome = stepFinalize,
                        onRefreshSteps = {
                            if (remoteSessionId != null && apiConfigured) {
                                HerbReviewRemote.ensureLoggedIn()
                                remoteFlow = HerbReviewRemote.fetchReviewSession(remoteSessionId!!).toFlowSteps()
                            }
                        },
                        onReturnForRecheck = {
                            if (!apiConfigured || remoteSessionId == null) {
                                stepFinalize = IntegrationOutcome.Fail("打回失败：当前无可打回的远程会话")
                            } else {
                                scope.launch {
                                    try {
                                        HerbReviewRemote.ensureLoggedIn()
                                        val returned = HerbReviewRemote.returnSessionForRecheck(remoteSessionId!!)
                                        reviewSessionFinishedCleanly = true
                                        stepSession = IntegrationOutcome.Ok(
                                            "已打回并挂起，已生成返工会话 ${returned.id.take(8)}…（${returned.steps.size} 条问题步骤）",
                                        )
                                        stepFinalize = IntegrationOutcome.Waiting
                                        phase = 1
                                        capturedCount = 0
                                        remoteFlow = null
                                        remoteSessionId = null
                                        onExitReview()
                                    } catch (e: Exception) {
                                        stepFinalize = IntegrationOutcome.Fail("打回失败：${e.message ?: e}")
                                    }
                                }
                            }
                        },
                        onFinishAndArchive = {
                            scope.launch {
                                reviewArchiveInFlight = true
                                try {
                                    val flowSteps = if (apiConfigured) {
                                        remoteFlow ?: emptyList()
                                    } else {
                                        remoteFlow ?: demoFlow
                                    }
                                    val orderedSteps = flowSteps.sortedBy { it.stepIndex }
                                    var archiveStatus = "offline_completed"
                                    if (apiConfigured && remoteSessionId != null) {
                                        try {
                                            HerbReviewRemote.ensureLoggedIn()
                                            val cur = HerbReviewRemote.fetchReviewSession(remoteSessionId!!)
                                            if (cur.status != "completed") {
                                                val fin = HerbReviewRemote.completeReviewSession(remoteSessionId!!)
                                                reviewSessionFinishedCleanly = true
                                                stepFinalize = IntegrationOutcome.Ok(
                                                    "会话 ${fin.id.take(8)}… 状态=${fin.status}",
                                                )
                                                archiveStatus = "completed"
                                            } else {
                                                reviewSessionFinishedCleanly = true
                                                stepFinalize = IntegrationOutcome.Ok("会话已完成归档")
                                                archiveStatus = "completed"
                                            }
                                        } catch (e: Exception) {
                                            stepFinalize = IntegrationOutcome.Fail(e.message ?: e.toString())
                                            archiveStatus = "archive_failed"
                                        }
                                    } else if (apiConfigured) {
                                        stepFinalize = IntegrationOutcome.NotApplicable
                                    }
                                    val sid = remoteSessionId
                                        ?: "offline-${rx.prescriptionNo}-${System.currentTimeMillis()}"
                                    val pid = remoteRxId ?: -1
                                    ReviewCompletionRepository.recordCompleted(
                                        context = appContext,
                                        employeeId = session.employeeId,
                                        sessionId = sid,
                                        prescriptionNo = rx.prescriptionNo,
                                        prescriptionId = pid,
                                        archiveStatus = archiveStatus,
                                        stepTotal = orderedSteps.size,
                                        stepCorrect = orderedSteps.count { it.matchStatus == "correct" },
                                        stepIncorrect = orderedSteps.count { it.matchStatus == "incorrect" },
                                        stepNeedsReview = orderedSteps.count { it.matchStatus == "needs_review" },
                                    )
                                    phase = 1
                                    capturedCount = 0
                                    remoteFlow = null
                                    remoteSessionId = null
                                    if (apiConfigured) {
                                        stepSession = IntegrationOutcome.Waiting
                                        stepFinalize = IntegrationOutcome.Waiting
                                    }
                                    onExitReview()
                                } finally {
                                    reviewArchiveInFlight = false
                                }
                            }
                        },
                        onStartNewReview = {
                            postNavAbandonSuspendNow()
                            phase = 1
                            capturedCount = 0
                            remoteFlow = null
                            remoteSessionId = null
                            if (apiConfigured) {
                                stepSession = IntegrationOutcome.Waiting
                                stepFinalize = IntegrationOutcome.Waiting
                            }
                        },
                        onExitWorkbench = {
                            postNavAbandonSuspendNow()
                            phase = 1
                            capturedCount = 0
                            remoteFlow = null
                            remoteSessionId = null
                            if (apiConfigured) {
                                stepSession = IntegrationOutcome.Waiting
                                stepFinalize = IntegrationOutcome.Waiting
                            }
                            onExitReview()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ReviewPhaseStepIndicator(phase: Int) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ReviewStepPill(
            stepIndex = 1,
            title = "选处方",
            icon = { Icon(Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(18.dp)) },
            state = stepState(phase, stepNumber = 1),
            modifier = Modifier.weight(1f),
        )
        ReviewStepPill(
            stepIndex = 2,
            title = "选图/拍照",
            icon = { Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp)) },
            state = stepState(phase, stepNumber = 2),
            modifier = Modifier.weight(1f),
        )
        ReviewStepPill(
            stepIndex = 3,
            title = "结果表",
            icon = { Icon(Icons.AutoMirrored.Outlined.FactCheck, contentDescription = null, modifier = Modifier.size(18.dp)) },
            state = stepState(phase, stepNumber = 3),
            modifier = Modifier.weight(1f),
        )
    }
}

private fun stepState(phase: Int, stepNumber: Int) = when {
    phase > stepNumber -> ReviewStepState.Done
    phase == stepNumber -> ReviewStepState.Active
    else -> ReviewStepState.Pending
}

private enum class ReviewStepState { Done, Active, Pending }

@Composable
private fun ReviewStepPill(
    stepIndex: Int,
    title: String,
    icon: @Composable () -> Unit,
    state: ReviewStepState,
    modifier: Modifier = Modifier,
) {
    val colors = when (state) {
        ReviewStepState.Done -> CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
        )
        ReviewStepState.Active -> CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primary,
        )
        ReviewStepState.Pending -> CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        )
    }
    val onC = when (state) {
        ReviewStepState.Done -> MaterialTheme.colorScheme.onPrimaryContainer
        ReviewStepState.Active -> MaterialTheme.colorScheme.onPrimary
        ReviewStepState.Pending -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Card(modifier = modifier, shape = RoundedCornerShape(12.dp), colors = colors) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            icon()
            Spacer(Modifier.width(6.dp))
            Column {
                Text("Step $stepIndex", style = MaterialTheme.typography.labelMedium, color = onC)
                Text(title, style = MaterialTheme.typography.bodySmall, color = onC, maxLines = 1)
            }
        }
    }
}

@Composable
private fun PhaseSelectPrescription(
    modifier: Modifier = Modifier,
    rx: ReviewPresetPrescriptionDemo,
    bootFailure: String?,
    apiConfigured: Boolean,
    confirmEnabled: Boolean,
    onConfirm: () -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text("第 1 步：选择处方", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text(
            text = when {
                !apiConfigured -> "当前为离线演示，无法创建正式复核会话。"
                bootFailure != null -> "在线处方暂不可用，以下为演示数据。"
                else -> "请核对下方处方信息，确认后进入拍照或相册识别。"
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (!apiConfigured || bootFailure != null) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
        Spacer(Modifier.height(10.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 360.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            PrescriptionSummaryCard(rx)
        }
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = onConfirm,
            enabled = confirmEnabled,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
        ) {
            Text("已选定该处方，开始复核（相册/相机识别）")
        }
    }
}

@Composable
private fun PrescriptionSummaryCard(rx: ReviewPresetPrescriptionDemo) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text("处方编号：${rx.prescriptionNo}", style = MaterialTheme.typography.titleSmall)
            rx.diagnosis?.takeIf { it.isNotBlank() }?.let {
                Text("诊断：$it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                rx.patientGender?.let { Text("性别：$it", style = MaterialTheme.typography.bodySmall) }
                rx.patientAge?.let { Text("年龄：$it", style = MaterialTheme.typography.bodySmall) }
            }
            rx.prescribedAt?.takeIf { it.isNotBlank() }?.let {
                Text("开方日期：$it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(8.dp))
            Text("药材清单（${rx.lines.size} 味）", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 220.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                rx.lines.forEach { line ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("${line.lineNo}. ${line.herbName}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        Text(
                            listOfNotNull(line.dosage, line.usageMethod).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StepErrorReportAlertDialog(
    step: ReviewFlowStepDemo,
    sessionId: String,
    onDismiss: () -> Unit,
    onSuccess: (sessionStepId: Int, successText: String, action: String) -> Unit,
    /** 上报或修正成功后拉取最新会话步骤（更新挂起状态、识别字段等） */
    onRefreshSession: suspend () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val sid = step.sessionStepId ?: return
    var reportDescription by remember { mutableStateOf("") }
    var adjustedHerb by remember { mutableStateOf("") }
    var reportSubmitting by remember { mutableStateOf(false) }
    var reportDialogError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(sid) {
        reportDescription = ""
        adjustedHerb = ""
        reportDialogError = null
    }

    AlertDialog(
        onDismissRequest = { if (!reportSubmitting) onDismiss() },
        title = { Text("上报识别错误 · 步骤 ${step.stepIndex}") },
        text = {
            Column {
                val adjustedInteraction = remember { MutableInteractionSource() }
                val descriptionInteraction = remember { MutableInteractionSource() }
                ImeShowWhenFocusedSideEffect(adjustedInteraction)
                ImeShowWhenFocusedSideEffect(descriptionInteraction)
                Text(
                    "${step.herbName} · 识别：${step.llmRecognizedName ?: "—"}",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = adjustedHerb,
                    onValueChange = { adjustedHerb = it; reportDialogError = null },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("直接修正为（可选，留空则按处方应付名）") },
                    singleLine = true,
                    interactionSource = adjustedInteraction,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = reportDescription,
                    onValueChange = { reportDescription = it; reportDialogError = null },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("报错说明（可选）") },
                    minLines = 2,
                    interactionSource = descriptionInteraction,
                )
                if (reportDialogError != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(reportDialogError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    enabled = !reportSubmitting,
                    onClick = {
                        scope.launch {
                            reportSubmitting = true
                            reportDialogError = null
                            try {
                                HerbReviewRemote.ensureLoggedIn()
                                val adjusted = adjustedHerb.trim().ifBlank { step.herbName }
                                HerbReviewRemote.patchReviewStep(
                                    sessionId = sessionId,
                                    stepId = sid,
                                    recognizedName = adjusted,
                                    matchStatus = if (adjusted == step.herbName) "correct" else "needs_review",
                                    reviewerComment = "manual_fix from=${step.llmRecognizedName ?: "—"} to=$adjusted",
                                )
                                onRefreshSession()
                                onSuccess(
                                    sid,
                                    "已直接修正并记录：${step.llmRecognizedName ?: "—"} → $adjusted",
                                    "adjusted",
                                )
                            } catch (e: Exception) {
                                reportDialogError = e.message ?: e.toString()
                            } finally {
                                reportSubmitting = false
                            }
                        }
                    },
                ) {
                    Text("直接修正")
                }
                TextButton(
                    enabled = !reportSubmitting,
                    onClick = {
                        scope.launch {
                            reportSubmitting = true
                            reportDialogError = null
                            try {
                                HerbReviewRemote.ensureLoggedIn()
                                val res = HerbReviewRemote.reportSessionStepError(
                                    sessionId = sessionId,
                                    stepId = sid,
                                    description = reportDescription.takeIf { it.isNotBlank() },
                                )
                                onRefreshSession()
                                onSuccess(
                                    sid,
                                    "已提交工单 ER-${res.errorReportId}（${res.status}），该会话已挂起，等待报错台裁决",
                                    "reported",
                                )
                            } catch (e: HttpException) {
                                val err = e.response()?.errorBody()?.string()?.take(200)
                                reportDialogError = err ?: (e.message ?: e.toString())
                            } catch (e: Exception) {
                                reportDialogError = e.message ?: e.toString()
                            } finally {
                                reportSubmitting = false
                            }
                        }
                    },
                ) {
                    if (reportSubmitting) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(6.dp))
                    }
                    Text("仅报错")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !reportSubmitting) { Text("取消") }
        },
    )
}

@Composable
private fun PhaseCapture(
    herbNames: List<String>,
    capturedCount: Int,
    apiConfigured: Boolean,
    sessionId: String?,
    orderedRemoteFlow: List<ReviewFlowStepDemo>?,
    canSubmitErrorReport: Boolean,
    recognitionTip: String?,
    isCapturing: Boolean,
    selectedImageBase64: String?,
    selectedImageLabel: String?,
    onSelectedImageChange: (base64: String?, label: String?) -> Unit,
    onRefreshSession: suspend () -> Unit = {},
    onCaptureOne: (String?) -> Unit,
    onUndoOne: () -> Unit,
    onNext: () -> Unit,
) {
    val context = LocalContext.current
    val lines = herbNames
    val nextLine = lines.getOrNull(capturedCount)
    val ordered = orderedRemoteFlow?.sortedBy { it.stepIndex }.orEmpty()
    val currentStep = ordered.getOrNull(capturedCount)
    val progressRatio = if (lines.isEmpty()) 0f else capturedCount.toFloat() / lines.size.toFloat()
    var reportTarget by remember { mutableStateOf<ReviewFlowStepDemo?>(null) }
    var reportedStepIds by remember { mutableStateOf(setOf<Int>()) }
    var lastReportSuccess by remember { mutableStateOf<String?>(null) }
    var imagePickError by remember { mutableStateOf<String?>(null) }
    val fileProviderAuthority = "${BuildConfig.APPLICATION_ID}.fileprovider"
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    val takePictureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val uri = pendingCameraUri
        if (uri == null) return@rememberLauncherForActivityResult
        if (!success) {
            imagePickError = "未保存照片，请重试拍照"
            return@rememberLauncherForActivityResult
        }
        val b64 = encodeImageToBase64(context, uri)
        if (b64 == null) {
            imagePickError = "相机照片读取失败"
            onSelectedImageChange(null, null)
        } else {
            onSelectedImageChange(b64, "相机拍摄")
            imagePickError = null
        }
    }

    val requestCameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val uri = pendingCameraUri
        if (!granted) {
            imagePickError = "需要相机权限才能拍照"
            return@rememberLauncherForActivityResult
        }
        if (uri != null) takePictureLauncher.launch(uri)
    }

    val galleryPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val b64 = encodeImageToBase64(context, uri)
        if (b64 == null) {
            imagePickError = "图片读取失败，请重试"
            onSelectedImageChange(null, null)
        } else {
            val label = uri.lastPathSegment?.trim()?.ifEmpty { null } ?: "相册"
            onSelectedImageChange(b64, label)
            imagePickError = null
        }
    }

    fun openCameraForStep() {
        if (nextLine == null || isCapturing) return
        if (!apiConfigured || sessionId.isNullOrBlank()) return
        val file = File(context.cacheDir, "herb_step_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(context, fileProviderAuthority, file)
        pendingCameraUri = uri
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) takePictureLauncher.launch(uri)
        else requestCameraPermission.launch(Manifest.permission.CAMERA)
    }

    Column(Modifier.fillMaxWidth()) {
        Text("第 2 步：相册选图 / 相机拍照识别", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text(
            text = "请按清单从上到下，每一味先选图或拍照，再点「识别并提交本味」。下方可查看整体进度。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "进度：$capturedCount / ${lines.size}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        LinearProgressIndicator(progress = { progressRatio }, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(10.dp))

        CaptureCurrentStepCard(
            nextLine = nextLine,
            currentStep = currentStep,
            capturedCount = capturedCount,
            totalCount = lines.size,
        )
        Spacer(Modifier.height(10.dp))

        val sid = currentStep?.sessionStepId
        val canReportStep =
            apiConfigured &&
                !sessionId.isNullOrBlank() &&
                sid != null &&
                canSubmitErrorReport &&
                sid !in reportedStepIds &&
                currentStep.hasErrorReport == false
        if (lastReportSuccess != null) {
            Text(
                lastReportSuccess!!,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(6.dp))
        }
        if (!recognitionTip.isNullOrBlank()) {
            Text(
                recognitionTip,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(6.dp))
        }
        if (canReportStep) {
            TextButton(
                onClick = { reportTarget = currentStep },
                enabled = !isCapturing,
            ) {
                Text("上报当前步识别问题")
            }
            Spacer(Modifier.height(4.dp))
        }

        if (apiConfigured && !sessionId.isNullOrBlank()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { galleryPicker.launch("image/*") },
                    enabled = nextLine != null && !isCapturing,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("相册选图", maxLines = 1)
                }
                OutlinedButton(
                    onClick = { openCameraForStep() },
                    enabled = nextLine != null && !isCapturing,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("相机拍照", maxLines = 1)
                }
            }
            if (!selectedImageLabel.isNullOrBlank() || selectedImageBase64 != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (selectedImageBase64 != null) {
                        "当前图像：$selectedImageLabel（已就绪，可点下方识别提交）"
                    } else {
                        "尚未选择图像"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!imagePickError.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    imagePickError!!,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.height(10.dp))
        }

        Button(
            onClick = {
                if (apiConfigured && !sessionId.isNullOrBlank() && selectedImageBase64.isNullOrBlank()) {
                    imagePickError = "请先使用「相册选图」或「相机拍照」"
                    return@Button
                }
                onCaptureOne(selectedImageBase64)
            },
            enabled = nextLine != null && !isCapturing && (sessionId.isNullOrBlank() || selectedImageBase64 != null),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
        ) {
            if (isCapturing) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("识别中，请稍候…")
            } else {
                Icon(Icons.Default.CameraAlt, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (nextLine != null) {
                        "识别并提交本味：$nextLine"
                    } else {
                        "已完成全部药材"
                    },
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = onUndoOne,
            enabled = capturedCount > 0 && !isCapturing,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
        ) {
            Text("回退上一步")
        }
        Spacer(Modifier.height(8.dp))
        TextButton(
            onClick = onNext,
            enabled = capturedCount >= lines.size && !isCapturing,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("进入结果表")
        }

        Spacer(Modifier.height(10.dp))

        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 240.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            lines.forEachIndexed { idx, herbName ->
                val remote = ordered.getOrNull(idx)
                val rowMatch = when {
                    idx < capturedCount -> remote?.matchStatus
                    idx == capturedCount -> remote?.matchStatus
                    else -> null
                }
                val herbColor = herbNameColorForMatchStatus(rowMatch)
                val status = when {
                    idx < capturedCount -> {
                        when (remote?.matchStatus) {
                            "correct" -> "已识别 · 一致"
                            "incorrect" -> "已识别 · 不符"
                            "needs_review" -> "已识别 · 待确认"
                            "pending" -> "已提交 · 待识别"
                            else -> "已提交"
                        }
                    }
                    idx == capturedCount && isCapturing -> "识别中…"
                    idx == capturedCount -> "当前待选图/拍照"
                    else -> "待选图"
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.CameraAlt, contentDescription = null, tint = herbColor)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "${idx + 1}. $herbName",
                            style = MaterialTheme.typography.bodyMedium,
                            color = herbColor,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (idx < lines.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                }
            }
        }
    }

    reportTarget?.let { step ->
        if (step.sessionStepId == null) return@let
        val sidSession = sessionId ?: return@let
        StepErrorReportAlertDialog(
            step = step,
            sessionId = sidSession,
            onDismiss = { reportTarget = null },
            onSuccess = { reportedId, msg, action ->
                reportedStepIds = reportedStepIds + reportedId
                lastReportSuccess = if (action == "adjusted") {
                    "$msg（修改操作已记录）"
                } else {
                    msg
                }
                reportTarget = null
            },
            onRefreshSession = onRefreshSession,
        )
    }
}

@Composable
private fun PhaseResultTable(
    flow: List<ReviewFlowStepDemo>,
    sessionId: String?,
    apiConfigured: Boolean,
    canSubmitErrorReport: Boolean,
    finalizeOutcome: IntegrationOutcome,
    onRefreshSteps: suspend () -> Unit = {},
    onReturnForRecheck: () -> Unit,
    onFinishAndArchive: () -> Unit,
    onStartNewReview: () -> Unit,
    onExitWorkbench: () -> Unit,
) {
    val ordered = flow.sortedBy { it.stepIndex }
    val summary = ReviewResultSummary.from(ordered)
    var rowFilter by rememberSaveable { mutableStateOf("all") }
    var reportTarget by remember { mutableStateOf<ReviewFlowStepDemo?>(null) }
    var reportedStepIds by remember { mutableStateOf(setOf<Int>()) }
    var lastReportSuccess by remember { mutableStateOf<String?>(null) }
    val hasRemainingIssues = summary.incorrect + summary.needsReview + summary.pending > 0
    val filtered = ordered.filter { step ->
        when (rowFilter) {
            "issue" -> step.matchStatus == "incorrect" || step.matchStatus == "needs_review"
            "pending" -> step.matchStatus == "pending"
            else -> true
        }
    }

    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth()) {
            Text("第 3 步：识别结果与人工复核", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            if (lastReportSuccess != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    lastReportSuccess!!,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.height(10.dp))
            ResultSummaryCard(
                summary = summary,
                sessionId = sessionId,
                finalizeOutcome = finalizeOutcome,
            )
            Spacer(Modifier.height(10.dp))
            ReviewOutcomeHintCard(
                summary = summary,
                hasRemainingIssues = hasRemainingIssues,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = rowFilter == "all",
                    onClick = { rowFilter = "all" },
                    label = { Text("全部 ${ordered.size}") },
                )
                FilterChip(
                    selected = rowFilter == "issue",
                    onClick = { rowFilter = "issue" },
                    label = { Text("问题 ${summary.incorrect + summary.needsReview}") },
                )
                FilterChip(
                    selected = rowFilter == "pending",
                    onClick = { rowFilter = "pending" },
                    label = { Text("待识别 ${summary.pending}") },
                )
            }
            Spacer(Modifier.height(8.dp))

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                shape = RoundedCornerShape(10.dp),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("药材", modifier = Modifier.weight(0.26f), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    Text("识别结果", modifier = Modifier.weight(0.37f), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    Text("人工复核 / 操作", modifier = Modifier.weight(0.37f), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(6.dp))
            filtered.forEachIndexed { idx, step ->
                if (idx > 0) {
                    HorizontalDivider(
                        Modifier.padding(vertical = 2.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                    )
                }
                val sid = step.sessionStepId
                val canReport = apiConfigured &&
                    sessionId != null &&
                    sid != null &&
                    canSubmitErrorReport &&
                    sid !in reportedStepIds &&
                    !step.hasErrorReport
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(modifier = Modifier.weight(0.26f)) {
                        Text(
                            text = "${step.stepIndex}. ${step.herbName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = herbNameColorForMatchStatus(step.matchStatus),
                            fontWeight = FontWeight.Medium,
                        )
                        when {
                            step.hasErrorReport -> Text(
                                "已有报错记录",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary,
                            )
                            sid != null && sid in reportedStepIds -> Text(
                                "本步已上报",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            canReport -> TextButton(onClick = { reportTarget = step }) {
                                Text("上报识别错误", style = MaterialTheme.typography.labelSmall)
                            }
                            apiConfigured && sessionId != null && !canSubmitErrorReport -> Text(
                                "无报错权限",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Text(
                        text = recognitionCell(step),
                        modifier = Modifier.weight(0.37f),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        text = errorInboxColumnText(step),
                        modifier = Modifier.weight(0.37f),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (!step.errorInboxDecision.isNullOrBlank()) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        Spacer(Modifier.height(10.dp))
        if (apiConfigured && sessionId != null && hasRemainingIssues) {
            FilledTonalButton(
                onClick = onReturnForRecheck,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text("打回并仅复核问题药材（${summary.incorrect + summary.needsReview + summary.pending} 项）")
            }
            Spacer(Modifier.height(8.dp))
        }
        ResultActionButtons(
            onFinishAndArchive = onFinishAndArchive,
            onStartNewReview = onStartNewReview,
            onExitWorkbench = onExitWorkbench,
        )
    }

    reportTarget?.let { step ->
        if (step.sessionStepId == null) return@let
        val sidSession = sessionId ?: return@let
        StepErrorReportAlertDialog(
            step = step,
            sessionId = sidSession,
            onDismiss = { reportTarget = null },
            onSuccess = { reportedId, msg, action ->
                reportedStepIds = reportedStepIds + reportedId
                lastReportSuccess = if (action == "adjusted") {
                    "$msg（修改操作已记录）"
                } else {
                    msg
                }
                reportTarget = null
            },
            onRefreshSession = onRefreshSteps,
        )
    }
}

private data class ReviewResultSummary(
    val total: Int,
    val correct: Int,
    val incorrect: Int,
    val needsReview: Int,
    val pending: Int,
) {
    companion object {
        fun from(steps: List<ReviewFlowStepDemo>): ReviewResultSummary {
            val total = steps.size
            val correct = steps.count { it.matchStatus == "correct" }
            val incorrect = steps.count { it.matchStatus == "incorrect" }
            val needsReview = steps.count { it.matchStatus == "needs_review" }
            val pending = steps.count { it.matchStatus == "pending" }
            return ReviewResultSummary(total, correct, incorrect, needsReview, pending)
        }
    }
}

@Composable
private fun CaptureCurrentStepCard(
    nextLine: String?,
    currentStep: ReviewFlowStepDemo?,
    capturedCount: Int,
    totalCount: Int,
) {
    val title = when {
        nextLine == null -> "当前步骤已完成"
        else -> "当前待复核药材"
    }
    val subtitlePlain = when {
        nextLine == null -> "已完成 $totalCount / $totalCount，可进入结果表查看汇总。"
        currentStep != null && !currentStep.llmRecognizedName.isNullOrBlank() -> null
        else -> "第 ${capturedCount + 1} 味 · 请核对并拍摄 $nextLine"
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        shape = RoundedCornerShape(14.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            if (subtitlePlain != null) {
                Text(
                    subtitlePlain,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (currentStep != null && !currentStep.llmRecognizedName.isNullOrBlank()) {
                val statusColor = herbNameColorForMatchStatus(currentStep.matchStatus)
                val muted = MaterialTheme.colorScheme.onSurfaceVariant
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(color = muted)) {
                            append("第 ${currentStep.stepIndex} 味 · 处方药材 ")
                        }
                        withStyle(SpanStyle(color = statusColor, fontWeight = FontWeight.SemiBold)) {
                            append(currentStep.herbName)
                        }
                        withStyle(SpanStyle(color = muted)) {
                            append(" · 当前识别 ")
                        }
                        withStyle(SpanStyle(color = statusColor, fontWeight = FontWeight.Medium)) {
                            append(currentStep.llmRecognizedName)
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            currentStep?.imageUri?.let { imageUri ->
                Spacer(Modifier.height(10.dp))
                ErrorReportStepImage(
                    imageUri = imageUri,
                    contentDescription = "当前步骤识图样例",
                )
            }
        }
    }
}

@Composable
private fun ReviewOutcomeHintCard(
    summary: ReviewResultSummary,
    hasRemainingIssues: Boolean,
) {
    val title: String
    val detail: String
    val container = if (hasRemainingIssues) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.primaryContainer
    }
    val content = if (hasRemainingIssues) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer
    }
    if (hasRemainingIssues) {
        val issueCount = summary.incorrect + summary.needsReview + summary.pending
        title = "建议先处理问题项"
        detail = "当前还有 $issueCount 项未闭环，建议先筛选“问题/待识别”并决定是否打回返工。"
    } else {
        title = "可以完成并归档"
        detail = "当前步骤均已闭环，可直接完成归档，并在“我的 · 复核历史”中留下记录。"
    }
    Surface(
        color = container.copy(alpha = 0.88f),
        shape = RoundedCornerShape(14.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = content)
            Spacer(Modifier.height(4.dp))
            Text(detail, style = MaterialTheme.typography.bodySmall, color = content)
        }
    }
}

@Composable
private fun ResultSummaryCard(
    summary: ReviewResultSummary,
    sessionId: String?,
    finalizeOutcome: IntegrationOutcome,
) {
    val clipboard = LocalClipboardManager.current
    var copiedHint by remember { mutableStateOf(false) }
    val summaryText = buildSessionSummaryText(summary, sessionId, finalizeOutcome)
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
    ) {
        Column(Modifier.padding(10.dp)) {
            Text("会话总结", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            sessionId?.let {
                Text(
                    text = "会话号：$it",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                StatMini("总步骤", summary.total.toString(), Modifier.weight(1f))
                StatMini("一致", summary.correct.toString(), Modifier.weight(1f))
                StatMini("不符", summary.incorrect.toString(), Modifier.weight(1f))
                StatMini("存疑", summary.needsReview.toString(), Modifier.weight(1f))
                StatMini("待识别", summary.pending.toString(), Modifier.weight(1f))
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = when (finalizeOutcome) {
                    is IntegrationOutcome.Ok -> "归档：${finalizeOutcome.detail}"
                    is IntegrationOutcome.Fail -> "归档失败：${finalizeOutcome.message}"
                    IntegrationOutcome.Working -> "归档中…"
                    IntegrationOutcome.Waiting -> "归档未执行"
                    IntegrationOutcome.NotApplicable -> "离线模式未归档"
                    IntegrationOutcome.Hidden -> ""
                },
                style = MaterialTheme.typography.bodySmall,
                color = when (finalizeOutcome) {
                    is IntegrationOutcome.Fail -> MaterialTheme.colorScheme.error
                    is IntegrationOutcome.Ok -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(summaryText))
                        copiedHint = true
                    },
                ) {
                    Text("复制摘要")
                }
                if (copiedHint) {
                    Text(
                        text = "已复制",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

private fun buildSessionSummaryText(
    summary: ReviewResultSummary,
    sessionId: String?,
    finalizeOutcome: IntegrationOutcome,
): String {
    val archive = when (finalizeOutcome) {
        is IntegrationOutcome.Ok -> "归档成功：${finalizeOutcome.detail}"
        is IntegrationOutcome.Fail -> "归档失败：${finalizeOutcome.message}"
        IntegrationOutcome.Working -> "归档中"
        IntegrationOutcome.Waiting -> "归档未执行"
        IntegrationOutcome.NotApplicable -> "离线模式未归档"
        IntegrationOutcome.Hidden -> ""
    }
    return buildString {
        append("复核会话总结\n")
        if (!sessionId.isNullOrBlank()) append("会话号：$sessionId\n")
        append("总步骤：${summary.total}，一致：${summary.correct}，不符：${summary.incorrect}，存疑：${summary.needsReview}，待识别：${summary.pending}\n")
        append(archive)
    }
}

@Composable
private fun StatMini(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ResultActionButtons(
    onFinishAndArchive: () -> Unit,
    onStartNewReview: () -> Unit,
    onExitWorkbench: () -> Unit,
) {
    var confirmExit by remember { mutableStateOf(false) }
    var confirmNew by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Button(
            onClick = onFinishAndArchive,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
        ) {
            Text("完成并归档（返回工作台）")
        }
        OutlinedButton(
            onClick = { confirmNew = true },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
        ) {
            Text("开始新的复核（本页重置）")
        }
        TextButton(
            onClick = { confirmExit = true },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("离开复核页")
        }
    }
    if (confirmExit) {
        AlertDialog(
            onDismissRequest = { confirmExit = false },
            title = { Text("离开复核？") },
            text = {
                Text(
                    "仅返回工作台，不会自动归档当前会话；未点「完成并归档」时会话可能在服务器上仍为进行中，可在工作台历史继续。",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmExit = false
                        onExitWorkbench()
                    },
                ) { Text("仍要离开") }
            },
            dismissButton = {
                TextButton(onClick = { confirmExit = false }) { Text("取消") }
            },
        )
    }
    if (confirmNew) {
        AlertDialog(
            onDismissRequest = { confirmNew = false },
            title = { Text("开始新的复核？") },
            text = {
                Text(
                    "将清空本页进度并回到第 1 步。若当前会话尚未归档，可在工作台「我的复核会话」中找回。",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmNew = false
                        onStartNewReview()
                    },
                ) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { confirmNew = false }) { Text("取消") }
            },
        )
    }
}

private fun recognitionCell(step: ReviewFlowStepDemo): String {
    val base = step.llmRecognizedName ?: "—"
    return "$base（${matchStatusLabel(step.matchStatus)}）"
}

/** 「人工复核/操作」列：仅展示报错台对应该步骤的裁决与处理人（数据来自 GET review-sessions 附加字段）。 */
private fun errorInboxColumnText(step: ReviewFlowStepDemo): String = formatErrorInboxColumn(
    decision = step.errorInboxDecision,
    agreedHerbName = step.errorInboxAgreedHerbName,
    reviewerName = step.errorInboxReviewerName,
    inboxComment = step.errorInboxComment,
    awaiting = step.errorInboxAwaiting,
)

private fun matchStatusLabel(status: String): String = when (status) {
    "correct" -> "一致"
    "incorrect" -> "不符"
    "needs_review" -> "存疑"
    "pending" -> "待识别"
    else -> status
}

/** 处方药材名：一致=绿；待识别=表面主色（暗色主题下偏白）；不符=主题红；存疑=橙。 */
@Composable
private fun herbNameColorForMatchStatus(matchStatus: String?): Color = when (matchStatus) {
    "correct" -> Color(0xFF4CAF50)
    "incorrect" -> MaterialTheme.colorScheme.error
    "needs_review" -> Color(0xFFFF9800)
    else -> MaterialTheme.colorScheme.onSurface
}

private fun encodeImageToBase64(context: android.content.Context, uri: android.net.Uri): String? {
    return try {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val sourceBytes = input.readBytes()
            if (sourceBytes.isEmpty()) return@use null

            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeByteArray(sourceBytes, 0, sourceBytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@use null

            // 防止大图直接解码导致内存和上传体积过大：先按采样率解码，再按最长边缩放。
            val maxDecodeEdge = 1600
            var sample = 1
            while ((bounds.outWidth / sample) > maxDecodeEdge || (bounds.outHeight / sample) > maxDecodeEdge) {
                sample *= 2
            }
            val decodeOps = android.graphics.BitmapFactory.Options().apply {
                inSampleSize = sample.coerceAtLeast(1)
                inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
            }
            val decoded = android.graphics.BitmapFactory.decodeByteArray(sourceBytes, 0, sourceBytes.size, decodeOps)
                ?: return@use null

            val targetMaxEdge = 1280
            val maxEdge = maxOf(decoded.width, decoded.height)
            val toUpload = if (maxEdge > targetMaxEdge) {
                val ratio = targetMaxEdge.toFloat() / maxEdge.toFloat()
                val nw = (decoded.width * ratio).toInt().coerceAtLeast(1)
                val nh = (decoded.height * ratio).toInt().coerceAtLeast(1)
                android.graphics.Bitmap.createScaledBitmap(decoded, nw, nh, true).also {
                    if (it != decoded) decoded.recycle()
                }
            } else {
                decoded
            }

            val out = java.io.ByteArrayOutputStream()
            val ok = toUpload.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, out)
            val resultBytes = out.toByteArray()
            toUpload.recycle()
            if (!ok || resultBytes.isEmpty()) null else Base64.getEncoder().encodeToString(resultBytes)
        }
    } catch (_: Exception) {
        null
    }
}

@Preview(showBackground = true, showSystemUi = true, name = "Review Home")
@Composable
private fun ReviewHomeScreenPreview() {
    HerbReviewTheme {
        ReviewHomeScreen(
            session = PharmacistSession(
                employeeId = "3070",
                displayName = "药师（3070）",
                isDepartmentDirector = false,
                canSubmitErrorReport = true,
            ),
        )
    }
}
