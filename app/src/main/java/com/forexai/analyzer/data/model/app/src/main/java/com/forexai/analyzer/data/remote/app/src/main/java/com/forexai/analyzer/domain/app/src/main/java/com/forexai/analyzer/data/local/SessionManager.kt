package com.forexai.analyzer.data.local

import android.content.Context
import com.forexai.analyzer.data.model.AccessRequest
import com.forexai.analyzer.data.model.PlanType
import com.forexai.analyzer.data.model.RequestStatus
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.util.UUID

class SessionManager(context: Context) {

    private val prefs = context.getSharedPreferences("forex_ai_prefs", Context.MODE_PRIVATE)
    private val gson = Gson()

    companion object {
        const val ADMIN_MASTER_PIN = "MZ2026ADMIN"
        const val OWNER_MPESA_NAME = "Milton Inocêncio"
        const val OWNER_MPESA_NUMBER = "84 201 9778"
    }

    var riskAccepted: Boolean
        get() = prefs.getBoolean("risk_accepted", false)
        set(value) = prefs.edit().putBoolean("risk_accepted", value).apply()

    var currentRequestId: String?
        get() = prefs.getString("current_request_id", null)
        set(value) = prefs.edit().putString("current_request_id", value).apply()

    var isLoggedInWithAccessCode: Boolean
        get() = prefs.getBoolean("logged_in_access", false)
        set(value) = prefs.edit().putBoolean("logged_in_access", value).apply()

    var signalsViewedCount: Int
        get() = prefs.getInt("signals_viewed_count", 0)
        set(value) = prefs.edit().putInt("signals_viewed_count", value).apply()

    fun getAllRequests(): MutableList<AccessRequest> {
        val json = prefs.getString("access_requests_json", null) ?: return mutableListOf()
        val type = object : TypeToken<MutableList<AccessRequest>>() {}.type
        return gson.fromJson(json, type) ?: mutableListOf()
    }

    private fun saveAllRequests(list: List<AccessRequest>) {
        prefs.edit().putString("access_requests_json", gson.toJson(list)).apply()
    }

    fun submitAccessRequest(name: String, phone: String, plan: PlanType): AccessRequest {
        val list = getAllRequests()
        val req = AccessRequest(
            id = UUID.randomUUID().toString().take(8).uppercase(),
            userName = name,
            userPhone = phone,
            selectedPlan = plan,
            status = RequestStatus.PENDING_ADMIN_APPROVAL
        )
        list.add(0, req)
        saveAllRequests(list)
        currentRequestId = req.id
        return req
    }

    fun adminApproveAndGenerateMpesaCode(requestId: String) {
        val list = getAllRequests()
        val idx = list.indexOfFirst { it.id == requestId }
        if (idx != -1) {
            val mpesaCode = "$OWNER_MPESA_NUMBER ($OWNER_MPESA_NAME)"
            list[idx] = list[idx].copy(
                status = RequestStatus.WAITING_MPESA_PAYMENT,
                mpesaPaymentCode = mpesaCode
            )
            saveAllRequests(list)
        }
    }

    fun submitPaymentProof(requestId: String, proofReference: String) {
        val list = getAllRequests()
        val idx = list.indexOfFirst { it.id == requestId }
        if (idx != -1) {
            list[idx] = list[idx].copy(
                status = RequestStatus.PROOF_SUBMITTED,
                paymentProofText = proofReference
            )
            saveAllRequests(list)
        }
    }

    fun adminValidateProofAndGenerateAccessCode(requestId: String) {
        val list = getAllRequests()
        val idx = list.indexOfFirst { it.id == requestId }
        if (idx != -1) {
            val req = list[idx]
            val now = System.currentTimeMillis()
            val durationMillis = req.selectedPlan.durationDays * 24L * 60L * 60L * 1000L
            val generatedAccessCode = "FAI-${req.selectedPlan.name.take(3)}-${(10000..99999).random()}"

            list[idx] = req.copy(
                status = RequestStatus.ACTIVE_ACCESS,
                accessCode = generatedAccessCode,
                activatedAtMillis = now,
                expiresAtMillis = now + durationMillis
            )
            saveAllRequests(list)
        }
    }

    fun loginWithAccessCode(code: String): Result<AccessRequest> {
        val list = getAllRequests()
        val idx = list.indexOfFirst { it.accessCode.equals(code.trim(), ignoreCase = true) }
        if (idx == -1) {
            return Result.failure(Exception("Código de acesso inválido ou inexistente."))
        }
        val req = list[idx]
        if (System.currentTimeMillis() > req.expiresAtMillis) {
            list[idx] = req.copy(status = RequestStatus.EXPIRED)
            saveAllRequests(list)
            isLoggedInWithAccessCode = false
            return Result.failure(Exception("O teu plano ${req.selectedPlan.title} EXPIROU. Renova para continuar."))
        }
        currentRequestId = req.id
        isLoggedInWithAccessCode = true
        return Result.success(req)
    }

    fun getActiveUserRequest(): AccessRequest? {
        val id = currentRequestId ?: return null
        val list = getAllRequests()
        val idx = list.indexOfFirst { it.id == id }
        if (idx == -1) return null
        val req = list[idx]

        if (req.status == RequestStatus.ACTIVE_ACCESS && System.currentTimeMillis() > req.expiresAtMillis) {
            val expired = req.copy(status = RequestStatus.EXPIRED)
            list[idx] = expired
            saveAllRequests(list)
            isLoggedInWithAccessCode = false
            return expired
        }
        return req
    }

    fun saveFeedback(rating: Int, comment: String) {
        val existing = prefs.getString("user_feedbacks", "") ?: ""
        val entry = "★$rating - $comment\n$existing"
        prefs.edit().putString("user_feedbacks", entry).apply()
    }
}
