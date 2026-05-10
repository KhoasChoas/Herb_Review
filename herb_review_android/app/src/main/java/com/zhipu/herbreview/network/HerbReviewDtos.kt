package com.zhipu.herbreview.network

import com.google.gson.annotations.SerializedName

data class LoginRequestDto(
    @SerializedName("employee_id") val employeeId: String,
    @SerializedName("password") val password: String,
)

data class ChangePasswordRequestDto(
    @SerializedName("current_password") val currentPassword: String,
    @SerializedName("new_password") val newPassword: String,
    @SerializedName("confirm_new_password") val confirmNewPassword: String,
)

data class TokenDto(
    @SerializedName("access_token") val accessToken: String,
    @SerializedName("token_type") val tokenType: String?,
)

data class PharmacistBriefDto(
    @SerializedName("id") val id: Int,
    @SerializedName("employee_id") val employeeId: String,
    @SerializedName("full_name") val fullName: String,
    @SerializedName("department") val department: String? = null,
    @SerializedName("job_title") val jobTitle: String? = null,
    @SerializedName("is_department_director") val isDepartmentDirector: Int = 0,
)

data class MeDto(
    @SerializedName("pharmacist") val pharmacist: PharmacistBriefDto,
)

data class HealthDto(
    @SerializedName("status") val status: String,
    @SerializedName("server_time") val serverTime: String? = null,
)

data class PageMetaDto(
    @SerializedName("total") val total: Int,
    @SerializedName("limit") val limit: Int,
    @SerializedName("offset") val offset: Int,
)

data class PrescriptionListItemDto(
    @SerializedName("id") val id: Int,
    @SerializedName("prescription_no") val prescriptionNo: String,
    @SerializedName("patient_name") val patientName: String?,
    @SerializedName("diagnosis") val diagnosis: String?,
    @SerializedName("prescribed_at") val prescribedAt: String?,
    @SerializedName("herb_kind_count") val herbKindCount: Int?,
)

data class PrescriptionPageDto(
    @SerializedName("items") val items: List<PrescriptionListItemDto>,
    @SerializedName("meta") val meta: PageMetaDto,
)

data class PrescriptionItemDto(
    @SerializedName("id") val id: Int,
    @SerializedName("line_no") val lineNo: Int,
    @SerializedName("herb_name") val herbName: String,
    @SerializedName("dosage") val dosage: String?,
    @SerializedName("usage_method") val usageMethod: String?,
)

data class PrescriptionDetailDto(
    @SerializedName("id") val id: Int,
    @SerializedName("prescription_no") val prescriptionNo: String,
    @SerializedName("patient_name") val patientName: String?,
    @SerializedName("diagnosis") val diagnosis: String?,
    @SerializedName("prescribed_at") val prescribedAt: String?,
    @SerializedName("herb_kind_count") val herbKindCount: Int?,
    @SerializedName("patient_gender") val patientGender: String? = null,
    @SerializedName("patient_age") val patientAge: String? = null,
    @SerializedName("items") val items: List<PrescriptionItemDto> = emptyList(),
)

data class CreateReviewSessionDto(
    @SerializedName("prescription_id") val prescriptionId: Int,
    @SerializedName("notes") val notes: String? = null,
    @SerializedName("status") val status: String = "in_progress",
    @SerializedName("llm_model_name") val llmModelName: String? = "default",
)

data class SessionStepDto(
    @SerializedName("id") val id: Int,
    @SerializedName("step_index") val stepIndex: Int,
    @SerializedName("prescription_item_id") val prescriptionItemId: Int?,
    @SerializedName("expected_herb_name") val expectedHerbName: String,
    @SerializedName("image_uri") val imageUri: String?,
    @SerializedName("llm_recognized_name") val llmRecognizedName: String?,
    @SerializedName("llm_confidence") val llmConfidence: Double?,
    @SerializedName("llm_raw_response") val llmRawResponse: String? = null,
    @SerializedName("match_status") val matchStatus: String,
    @SerializedName("reviewer_comment") val reviewerComment: String?,
    @SerializedName("error_inbox_awaiting") val errorInboxAwaiting: Boolean = false,
    @SerializedName("error_inbox_decision") val errorInboxDecision: String? = null,
    @SerializedName("error_inbox_agreed_herb_name") val errorInboxAgreedHerbName: String? = null,
    @SerializedName("error_inbox_comment") val errorInboxComment: String? = null,
    @SerializedName("error_inbox_reviewer_name") val errorInboxReviewerName: String? = null,
)

data class SessionStatusPatchDto(
    @SerializedName("status") val status: String,
    @SerializedName("notes") val notes: String? = null,
)

data class ReviewSessionDto(
    @SerializedName("id") val id: String,
    @SerializedName("prescription_id") val prescriptionId: Int,
    @SerializedName("prescription_no") val prescriptionNo: String? = null,
    @SerializedName("created_by_pharmacist_id") val createdByPharmacistId: Int,
    @SerializedName("status") val status: String,
    @SerializedName("llm_model_name") val llmModelName: String?,
    @SerializedName("notes") val notes: String?,
    @SerializedName("created_at") val createdAt: String,
    @SerializedName("updated_at") val updatedAt: String,
    @SerializedName("steps") val steps: List<SessionStepDto> = emptyList(),
)

data class DirectorWorkRowDto(
    @SerializedName("session_id") val sessionId: String,
    @SerializedName("session_started_at") val sessionStartedAt: String?,
    @SerializedName("session_status") val sessionStatus: String?,
    @SerializedName("prescription_no") val prescriptionNo: String?,
    @SerializedName("patient_name") val patientName: String?,
    @SerializedName("diagnosis") val diagnosis: String?,
    @SerializedName("created_by_name") val createdByName: String?,
    @SerializedName("created_by_employee_id") val createdByEmployeeId: String?,
    @SerializedName("step_total") val stepTotal: Int?,
    @SerializedName("step_correct") val stepCorrect: Int?,
    @SerializedName("step_incorrect") val stepIncorrect: Int?,
    @SerializedName("step_needs_review") val stepNeedsReview: Int?,
    @SerializedName("step_manual_fix") val stepManualFix: Int?,
    @SerializedName("error_reports_filed") val errorReportsFiled: Int?,
    @SerializedName("error_reports_pending") val errorReportsPending: Int?,
    @SerializedName("error_reports_resolved") val errorReportsResolved: Int?,
    @SerializedName("return_count") val returnCount: Int?,
    @SerializedName("reviewing_doctor") val reviewingDoctor: String?,
    @SerializedName("reviewing_doctor_employee_id") val reviewingDoctorEmployeeId: String?,
)

data class DirectorAuditLogDto(
    @SerializedName("id") val id: Int,
    @SerializedName("action") val action: String,
    @SerializedName("session_id") val sessionId: String,
    @SerializedName("detail") val detail: String?,
    @SerializedName("created_at") val createdAt: String,
    @SerializedName("pharmacist_name") val pharmacistName: String?,
    @SerializedName("pharmacist_employee_id") val pharmacistEmployeeId: String?,
)

data class DirectorErrorTimelineDto(
    @SerializedName("error_report_id") val errorReportId: Int,
    @SerializedName("session_id") val sessionId: String? = null,
    @SerializedName("description") val description: String? = null,
    @SerializedName("reported_at") val reportedAt: String?,
    @SerializedName("report_status") val reportStatus: String?,
    @SerializedName("step_index") val stepIndex: Int?,
    @SerializedName("step_image_uri") val stepImageUri: String? = null,
    @SerializedName("expected_herb_name") val expectedHerbName: String?,
    @SerializedName("llm_recognized_name") val llmRecognizedName: String?,
    @SerializedName("reported_by_name") val reportedByName: String?,
    @SerializedName("prescription_no") val prescriptionNo: String?,
    @SerializedName("review_id") val reviewId: Int?,
    @SerializedName("reviewed_at") val reviewedAt: String?,
    @SerializedName("reviewer_name") val reviewerName: String?,
    @SerializedName("decision") val decision: String?,
    @SerializedName("agreed_herb_name") val agreedHerbName: String?,
    @SerializedName("review_comment") val reviewComment: String?,
)

data class ErrorReportReviewCreateDto(
    @SerializedName("decision") val decision: String,
    @SerializedName("agreed_herb_name") val agreedHerbName: String? = null,
    @SerializedName("comment") val comment: String? = null,
)

data class SessionStepErrorReportBodyDto(
    @SerializedName("description") val description: String? = null,
)

data class ErrorReportCreatedDto(
    @SerializedName("error_report_id") val errorReportId: Int,
    @SerializedName("status") val status: String,
)

data class HerbRecognitionRequestDto(
    @SerializedName("session_id") val sessionId: String,
    @SerializedName("step_id") val stepId: Int,
    @SerializedName("expected_herb_name") val expectedHerbName: String? = null,
    @SerializedName("image_base64") val imageBase64: String,
)

data class HerbRecognitionCandidateDto(
    @SerializedName("name") val name: String,
    @SerializedName("mapped_name") val mappedName: String? = null,
    @SerializedName("score") val score: Double,
)

data class HerbRecognitionResponseDto(
    @SerializedName("provider") val provider: String?,
    @SerializedName("recognized_name") val recognizedName: String?,
    @SerializedName("original_name") val originalName: String? = null,
    @SerializedName("confidence") val confidence: Double?,
    @SerializedName("match_status") val matchStatus: String?,
    @SerializedName("candidates") val candidates: List<HerbRecognitionCandidateDto> = emptyList(),
)
