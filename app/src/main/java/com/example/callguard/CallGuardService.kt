package com.example.callguard

import android.telecom.Call
import android.telecom.CallScreeningService

class CallGuardService : CallScreeningService() {

    override fun onScreenCall(callDetails: Call.Details) {
        val rawNumber = callDetails.handle?.schemeSpecificPart.orEmpty()
        val isFavoritesOnly = isFavoritesOnlyEnabled(this)
        val allowedByFavorite = !isFavoritesOnly || isStarredContact(this, rawNumber)
        val shouldBlock = !allowedByFavorite

        val response = CallResponse.Builder()
            .setDisallowCall(shouldBlock)
            .setRejectCall(shouldBlock)
            .setSkipCallLog(false)
            .setSkipNotification(shouldBlock)
            .build()

        // إرسال القرار للنظام فوراً لتقليل وقت الرنين أو التأخير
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
