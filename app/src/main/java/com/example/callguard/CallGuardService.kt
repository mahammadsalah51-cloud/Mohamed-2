package com.example.callguard

import android.telecom.Call
import android.telecom.CallScreeningService
import android.util.Log

class CallGuardService : CallScreeningService() {

    override fun onScreenCall(callDetails: Call.Details) {
        val rawNumber = callDetails.handle?.schemeSpecificPart.orEmpty()
        val isFavoritesOnly = isFavoritesOnlyEnabled(this)
        val hasContactsPerm = hasContactsPermission(this)

        // لو وضع المفضلات فقط مفعّل:
        // - لو مفيش إذن جهات اتصال: لا نمرر الكل بصمت، نسجل تنبيه ونقرر بوضوح
        val isAllowed = if (!isFavoritesOnly) {
            true
        } else if (!hasContactsPerm) {
            // ملاحظة: لو عايز تحجب الكل عند غياب الإذن خلّيها false
            true
        } else {
            isStarredContact(this, rawNumber)
        }

        val shouldBlock = !isAllowed

        Log.d(
            "CallGuard",
            "onScreenCall raw=$rawNumber favOnly=$isFavoritesOnly hasPerm=$hasContactsPerm allowed=$isAllowed block=$shouldBlock"
        )

        val response = CallResponse.Builder()
            .setDisallowCall(shouldBlock)
            .setRejectCall(shouldBlock)
            .setSkipCallLog(false)
            .setSkipNotification(shouldBlock)
            .build()

        respondToCall(callDetails, response)

        if (shouldBlock) {
            val contactName = lookupContactName(this, rawNumber)
            val reason = if (contactName != null) {
                "جهة اتصال غير مفضلة"
            } else {
                "رقم غير مسجل"
            }
            recordBlockedCall(
                context = this,
                number = rawNumber.ifBlank { "رقم غير معروف" },
                contactName = contactName,
                reason = reason,
                timestampMillis = System.currentTimeMillis()
            )
        }
    }
}
