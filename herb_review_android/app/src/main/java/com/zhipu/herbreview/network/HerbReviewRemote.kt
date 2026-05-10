package com.zhipu.herbreview.network

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import com.zhipu.herbreview.BuildConfig
import com.zhipu.herbreview.data.DirectorAuditLogRow
import com.zhipu.herbreview.data.DirectorErrorTimelineRow
import com.zhipu.herbreview.data.DirectorSessionStepRow
import com.zhipu.herbreview.data.DirectorWorkOverviewRow
import com.zhipu.herbreview.data.ReviewFlowStepDemo
import com.zhipu.herbreview.data.ReviewPresetPrescriptionDemo
import com.zhipu.herbreview.data.ReviewPrescriptionLineDemo
import com.zhipu.herbreview.model.PharmacistSession
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.net.URI
import java.util.concurrent.TimeUnit

private object HerbApiAuth {
    @Volatile
    var bearerToken: String? = null

    @Volatile
    var devPharmacistId: String? = null
}

object HerbReviewRemote {

    private val gson: Gson = GsonBuilder().serializeNulls().create()

    /**
     * API 根地址：**固定为模拟器宿主机方式**，不会使用 [BuildConfig.HERB_API_BASE_URL] 里的局域网主机名。
     * 优先 [BuildConfig.HERB_API_BASE_URL_EMULATOR]（可填 `http://10.0.2.2:8000/`）；
     * 未配置时从主地址解析端口，生成 `http://10.0.2.2:端口`。
     * 真机临时联调：可把 `herbApi.baseUrlEmulator` 设为手机能访问的 `http://<电脑IP>:端口/`（仍会优先于推断的 10.0.2.2）。
     */
    fun resolvedApiOrigin(): String {
        val primary = BuildConfig.HERB_API_BASE_URL.trim().trimEnd('/')
        val emulatorOnly = BuildConfig.HERB_API_BASE_URL_EMULATOR.trim().trimEnd('/')
        return when {
            emulatorOnly.isNotEmpty() -> emulatorOnly
            primary.isNotEmpty() -> inferEmulatorLoopback(primary)
            else -> ""
        }
    }

    private fun inferEmulatorLoopback(primary: String): String {
        if (primary.isBlank()) return ""
        return try {
            val u = URI(primary)
            val scheme = u.scheme ?: "http"
            val port = u.port
            val portPart = if (port > 0) ":$port" else ""
            "$scheme://10.0.2.2$portPart"
        } catch (_: Exception) {
            "http://10.0.2.2:8000"
        }
    }

    private val api: HerbReviewApi? by lazy {
        val base = resolvedApiOrigin().trim().trimEnd('/')
        if (base.isEmpty()) return@lazy null
        val normalized = "$base/api/v1/"
        val logging = HttpLoggingInterceptor().apply { level = HttpLoggingInterceptor.Level.BASIC }
        val auth = Interceptor { chain ->
            val token = HerbApiAuth.bearerToken
            val devId = HerbApiAuth.devPharmacistId
            val builder = chain.request().newBuilder()
            if (!token.isNullOrBlank()) {
                builder.header("Authorization", "Bearer $token")
            } else if (!devId.isNullOrBlank()) {
                builder.header("X-Dev-Pharmacist-Id", devId)
            }
            val req = builder.build()
            chain.proceed(req)
        }
        // Local PyTorch first load + large image base64 can exceed 30s without server-side warmup
        val client = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .addInterceptor(auth)
            .addInterceptor(logging)
            .build()
        Retrofit.Builder()
            .baseUrl(normalized)
            .client(client)
            .addConverterFactory(GsonConverterFactory.create(gson))
            .build()
            .create(HerbReviewApi::class.java)
    }

    fun isConfigured(): Boolean = resolvedApiOrigin().isNotBlank()

    fun logout() {
        HerbApiAuth.bearerToken = null
        HerbApiAuth.devPharmacistId = null
    }

    suspend fun loginWithPassword(employeeId: String, password: String): PharmacistSession {
        val service = api ?: throw IllegalStateException("API 未配置")
        logout()
        val body = LoginRequestDto(employeeId = employeeId.trim(), password = password)
        val token = service.login(body).accessToken
        HerbApiAuth.bearerToken = token
        val me = service.me().pharmacist
        return PharmacistSession(
            employeeId = me.employeeId,
            displayName = me.fullName,
            isDepartmentDirector = me.isDepartmentDirector == 1,
            canSubmitErrorReport = true,
        )
    }

    suspend fun ensureLoggedIn() {
        val service = api ?: return
        if (!HerbApiAuth.bearerToken.isNullOrBlank() || !HerbApiAuth.devPharmacistId.isNullOrBlank()) {
            return
        }
        val eid = BuildConfig.HERB_API_LOGIN_EMPLOYEE_ID.trim()
        val pw = BuildConfig.HERB_API_LOGIN_PASSWORD
        val devId = BuildConfig.HERB_API_DEV_PHARMACIST_ID.trim()
        if (eid.isEmpty()) {
            if (devId.isNotEmpty()) {
                HerbApiAuth.devPharmacistId = devId
                return
            }
            throw IllegalStateException("local.properties：请设置 herbApi.loginEmployeeId 或 herbApi.devPharmacistId")
        }
        val body = LoginRequestDto(employeeId = eid, password = pw)
        try {
            val token = service.login(body).accessToken
            HerbApiAuth.bearerToken = token
        } catch (e: Exception) {
            if (e is HttpException && e.code() == 401) {
                throw IllegalStateException(
                    "登录失败 401：请检查 herbApi.loginEmployeeId / herbApi.loginPassword",
                )
            }
            throw e
        }
    }

    suspend fun changePassword(
        currentPassword: String,
        newPassword: String,
        confirmNewPassword: String,
    ) {
        val service = api ?: throw IllegalStateException("API 未配置")
        ensureLoggedIn()
        try {
            service.changePassword(
                ChangePasswordRequestDto(
                    currentPassword = currentPassword,
                    newPassword = newPassword,
                    confirmNewPassword = confirmNewPassword,
                ),
            )
        } catch (e: HttpException) {
            val detail = fastApiDetailOrNull(e)
            throw IllegalStateException(detail ?: (e.message() ?: "修改失败（${e.code()}）"))
        }
    }

    private fun fastApiDetailOrNull(e: HttpException): String? {
        val raw = try {
            e.response()?.errorBody()?.string()
        } catch (_: Exception) {
            null
        } ?: return null
        return try {
            val el = JsonParser.parseString(raw).asJsonObject.get("detail") ?: return null
            when {
                el.isJsonNull -> null
                el.isJsonPrimitive -> el.asString
                el.isJsonArray -> el.asJsonArray.joinToString { it.asString }
                else -> el.toString()
            }
        } catch (_: Exception) {
            raw.take(160)
        }
    }

    suspend fun fetchPresetPrescription(): PrescriptionDetailDto {
        val service = api ?: throw IllegalStateException("API 未配置")
        val q = BuildConfig.HERB_API_PRESET_PRESCRIPTION_NO.trim()
        val page = service.listPrescriptions(q = q, limit = 30, offset = 0)
        val first = page.items.firstOrNull { it.prescriptionNo == q }
            ?: page.items.firstOrNull()
            ?: throw IllegalStateException("未找到处方：$q")
        return service.getPrescription(first.id)
    }

    suspend fun fetchPrescriptionById(id: Int): PrescriptionDetailDto {
        val service = api ?: throw IllegalStateException("API 未配置")
        return service.getPrescription(id)
    }

    suspend fun fetchServerTime(): String? {
        val service = api ?: throw IllegalStateException("API 未配置")
        return service.health().serverTime
    }

    suspend fun createReviewSession(prescriptionId: Int): ReviewSessionDto {
        val service = api ?: throw IllegalStateException("API 未配置")
        return service.createReviewSession(CreateReviewSessionDto(prescriptionId = prescriptionId))
    }

    suspend fun fetchReviewSession(sessionId: String): ReviewSessionDto {
        val service = api ?: throw IllegalStateException("API 未配置")
        return service.getReviewSession(sessionId)
    }

    suspend fun fetchRecentReviewSessions(
        limit: Int = 20,
        prescriptionId: Int? = null,
        mine: Boolean? = null,
    ): List<ReviewSessionDto> {
        val service = api ?: throw IllegalStateException("API 未配置")
        return service.listReviewSessions(limit = limit, prescriptionId = prescriptionId, mine = mine)
    }

    suspend fun reportSessionStepError(
        sessionId: String,
        stepId: Int,
        description: String? = null,
    ): ErrorReportCreatedDto {
        val service = api ?: throw IllegalStateException("API 未配置")
        return service.reportSessionStepError(
            sessionId = sessionId,
            stepId = stepId,
            body = SessionStepErrorReportBodyDto(description = description),
        )
    }

    suspend fun patchReviewStep(
        sessionId: String,
        stepId: Int,
        recognizedName: String?,
        matchStatus: String,
        reviewerComment: String = "拍摄识别回写",
        llmConfidence: Double? = null,
        llmRawResponse: String? = null,
        includeLlmFields: Boolean = false,
    ): SessionStepDto {
        val service = api ?: throw IllegalStateException("API 未配置")
        val body = JsonObject()
        if (recognizedName == null) {
            body.add("llm_recognized_name", JsonNull.INSTANCE)
        } else {
            body.add("llm_recognized_name", JsonPrimitive(recognizedName))
        }
        body.add("match_status", JsonPrimitive(matchStatus))
        body.add("reviewer_comment", JsonPrimitive(reviewerComment))
        if (includeLlmFields) {
            if (llmConfidence == null) {
                body.add("llm_confidence", JsonNull.INSTANCE)
            } else {
                body.add("llm_confidence", JsonPrimitive(llmConfidence))
            }
            if (llmRawResponse == null) {
                body.add("llm_raw_response", JsonNull.INSTANCE)
            } else {
                body.add("llm_raw_response", JsonPrimitive(llmRawResponse))
            }
        }
        return service.patchSessionStep(sessionId = sessionId, stepId = stepId, body = body)
    }

    suspend fun patchReviewStepUndoCapture(sessionId: String, stepId: Int): SessionStepDto =
        patchReviewStep(
            sessionId = sessionId,
            stepId = stepId,
            recognizedName = null,
            matchStatus = "pending",
            reviewerComment = "undo capture",
            llmConfidence = null,
            llmRawResponse = null,
            includeLlmFields = true,
        )

    suspend fun completeReviewSession(sessionId: String): ReviewSessionDto {
        val service = api ?: throw IllegalStateException("API 未配置")
        return service.patchSessionStatus(
            sessionId = sessionId,
            body = SessionStatusPatchDto(status = "completed"),
        )
    }

    /** 复核中切换 Tab / 退出流程：挂起到工作台「挂起队列」（draft + suspended_nav_abandon=1）。 */
    suspend fun suspendSessionNavAbandon(sessionId: String): ReviewSessionDto {
        val service = api ?: throw IllegalStateException("API 未配置")
        ensureLoggedIn()
        return service.patchSessionStatus(
            sessionId = sessionId,
            body = SessionStatusPatchDto(
                status = "draft",
                notes = "suspended_nav_abandon=1",
            ),
        )
    }

    suspend fun returnSessionForRecheck(sessionId: String): ReviewSessionDto {
        val service = api ?: throw IllegalStateException("API 未配置")
        return service.returnSessionForRecheck(sessionId = sessionId)
    }

    suspend fun fetchDirectorOverview(): List<DirectorWorkRowDto> {
        val service = api ?: throw IllegalStateException("API 未配置")
        return service.directorWorkOverview(limit = 200, offset = 0)
    }

    suspend fun fetchDirectorErrorTimeline(limit: Int = 500, offset: Int = 0): List<DirectorErrorTimelineDto> {
        val service = api ?: throw IllegalStateException("API 未配置")
        return service.directorErrorTimeline(limit = limit.coerceIn(1, 500), offset = offset.coerceAtLeast(0))
    }

    suspend fun fetchDirectorAuditLogs(sessionId: String? = null, limit: Int = 200, offset: Int = 0): List<DirectorAuditLogDto> {
        val service = api ?: throw IllegalStateException("API 未配置")
        val sid = sessionId?.trim()?.ifEmpty { null }
        return service.directorAuditLogs(
            sessionId = sid,
            limit = limit.coerceIn(1, 500),
            offset = offset.coerceAtLeast(0),
        )
    }

    suspend fun searchPrescriptions(q: String, limit: Int = 40): PrescriptionPageDto {
        val service = api ?: throw IllegalStateException("API 未配置")
        val trimmed = q.trim()
        return service.listPrescriptions(
            q = trimmed.ifEmpty { null },
            limit = limit.coerceIn(1, 200),
            offset = 0,
        )
    }

    suspend fun fetchErrorReportsInbox(
        limit: Int = 80,
        offset: Int = 0,
        status: String? = null,
        pendingOnly: Boolean? = null,
        reviewedOnly: Boolean? = null,
    ): List<DirectorErrorTimelineDto> {
        val service = api ?: throw IllegalStateException("API 未配置")
        return service.listErrorReports(
            limit = limit.coerceIn(1, 500),
            offset = offset,
            status = status,
            pendingOnly = pendingOnly,
            reviewedOnly = reviewedOnly,
        )
    }

    suspend fun submitErrorReportReview(
        reportId: Int,
        decision: String,
        agreedHerbName: String? = null,
        comment: String? = null,
    ): DirectorErrorTimelineDto {
        val service = api ?: throw IllegalStateException("API 未配置")
        return service.submitErrorReportReview(
            reportId = reportId,
            body = ErrorReportReviewCreateDto(
                decision = decision,
                agreedHerbName = agreedHerbName,
                comment = comment,
            ),
        )
    }

    suspend fun recognizeHerbByImage(
        sessionId: String,
        stepId: Int,
        expectedHerbName: String?,
        imageBase64: String,
    ): HerbRecognitionResponseDto {
        val service = api ?: throw IllegalStateException("API 未配置")
        return service.recognizeHerb(
            HerbRecognitionRequestDto(
                sessionId = sessionId,
                stepId = stepId,
                expectedHerbName = expectedHerbName,
                imageBase64 = imageBase64,
            ),
        )
    }
}

fun PrescriptionDetailDto.toPresetDemo(): ReviewPresetPrescriptionDemo =
    ReviewPresetPrescriptionDemo(
        prescriptionNo = prescriptionNo,
        diagnosis = diagnosis,
        patientGender = patientGender,
        patientAge = patientAge,
        prescribedAt = prescribedAt,
        lines = items.map {
            ReviewPrescriptionLineDemo(
                lineNo = it.lineNo,
                herbName = it.herbName,
                dosage = it.dosage,
                usageMethod = it.usageMethod,
            )
        },
    )

fun ReviewSessionDto.toFlowSteps(): List<ReviewFlowStepDemo> =
    steps.sortedBy { it.stepIndex }.map { s ->
        ReviewFlowStepDemo(
            stepIndex = s.stepIndex,
            herbName = s.expectedHerbName,
            imageUri = s.imageUri,
            llmRecognizedName = s.llmRecognizedName,
            matchStatus = s.matchStatus,
            reviewDecision = null,
            reviewAgreedHerbName = null,
            reviewerName = null,
            reviewComment = s.reviewerComment,
            hasErrorReport = false,
            errorInboxAwaiting = s.errorInboxAwaiting,
            errorInboxDecision = s.errorInboxDecision,
            errorInboxAgreedHerbName = s.errorInboxAgreedHerbName,
            errorInboxComment = s.errorInboxComment,
            errorInboxReviewerName = s.errorInboxReviewerName,
            sessionStepId = s.id,
        )
    }

fun DirectorWorkRowDto.toOverviewRow(): DirectorWorkOverviewRow =
    DirectorWorkOverviewRow(
        sessionId = sessionId,
        sessionStartedAt = sessionStartedAt.orEmpty(),
        sessionStatus = sessionStatus.orEmpty(),
        prescriptionNo = prescriptionNo.orEmpty(),
        patientName = patientName,
        diagnosis = diagnosis,
        createdByName = createdByName.orEmpty(),
        createdByEmployeeId = createdByEmployeeId.orEmpty(),
        stepTotal = stepTotal ?: 0,
        stepCorrect = stepCorrect ?: 0,
        stepIncorrect = stepIncorrect ?: 0,
        stepNeedsReview = stepNeedsReview ?: 0,
        stepManualFix = stepManualFix ?: 0,
        errorReportsFiled = errorReportsFiled ?: 0,
        errorReportsPending = errorReportsPending ?: 0,
        errorReportsResolved = errorReportsResolved ?: 0,
        returnCount = returnCount ?: 0,
        reviewingDoctor = reviewingDoctor,
        reviewingDoctorEmployeeId = reviewingDoctorEmployeeId,
    )

fun SessionStepDto.toDirectorStep(sessionId: String): DirectorSessionStepRow =
    DirectorSessionStepRow(
        sessionId = sessionId,
        sessionStepId = id,
        stepIndex = stepIndex,
        herbName = expectedHerbName,
        llmRecognizedName = llmRecognizedName,
        matchStatus = matchStatus,
        reviewDecision = null,
        reviewAgreedHerbName = null,
        reviewerName = null,
        reviewComment = reviewerComment,
        hasErrorReport = false,
        errorInboxAwaiting = errorInboxAwaiting,
        errorInboxDecision = errorInboxDecision,
        errorInboxAgreedHerbName = errorInboxAgreedHerbName,
        errorInboxComment = errorInboxComment,
        errorInboxReviewerName = errorInboxReviewerName,
    )

fun DirectorAuditLogDto.toAuditLogRow(): DirectorAuditLogRow =
    DirectorAuditLogRow(
        id = id,
        action = action,
        sessionId = sessionId,
        detail = detail,
        createdAt = createdAt,
        pharmacistName = pharmacistName,
        pharmacistEmployeeId = pharmacistEmployeeId,
    )

fun DirectorErrorTimelineDto.toErrorTimelineRow(): DirectorErrorTimelineRow =
    DirectorErrorTimelineRow(
        errorReportId = errorReportId,
        reportedAt = reportedAt.orEmpty(),
        reportStatus = reportStatus.orEmpty(),
        stepIndex = stepIndex ?: 0,
        stepImageUri = stepImageUri,
        expectedHerbName = expectedHerbName.orEmpty(),
        llmRecognizedName = llmRecognizedName,
        reportedByName = reportedByName.orEmpty(),
        prescriptionNo = prescriptionNo.orEmpty(),
        reviewId = reviewId,
        reviewedAt = reviewedAt,
        reviewerName = reviewerName,
        decision = decision,
        agreedHerbName = agreedHerbName,
        reviewComment = reviewComment,
        sessionId = sessionId,
        description = description,
    )
