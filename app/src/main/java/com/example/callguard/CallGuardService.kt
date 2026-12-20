package com.example.callguard

import android.os.Build
import android.telecom.Call
import android.telecom.CallScreeningService
import android.util.Log

class CallGuardService : CallScreeningService() {

    override fun onScreenCall(callDetails: Call.Details) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            callDetails.callDirection == Call.Details.DIRECTION_OUTGOING
        ) {
            respondToCall(callDetails, CallResponse.Builder().build())
            return
        }

        val rawNumber = callDetails.handle?.schemeSpecificPart.orEmpty().trim()
        val favoritesOnly = CallGuardPrefs.isFavoritesOnlyEnabled(this)
        val hasContactsPerm = CallGuardPrefs.hasContactsPermission(this)

        val isFavoriteAllowed = if (!favoritesOnly) {
            true
        } else if (!hasContactsPerm || rawNumber.isBlank()) {
            false
        } else {
            CallGuardPrefs.isStarredContact(this, rawNumber)
        }

        val shouldBlock = favoritesOnly && !isFavoriteAllowed

        Log.d(
            "CallGuard",
            "onScreenCall num=$rawNumber favOnly=$favoritesOnly perm=$hasContactsPerm allowed=$isFavoriteAllowed block=$shouldBlock"
        )

        val response = CallResponse.Builder()
            .setDisallowCall(shouldBlock)
            .setRejectCall(shouldBlock)
            .setSkipCallLog(false)
            .setSkipNotification(shouldBlock)
            .build()

        respondToCall(callDetails, response)

        if (shouldBlock) {
            val contactName = if (hasContactsPerm && rawNumber.isNotBlank()) {
                CallGuardPrefs.lookupContactName(this, rawNumber)
            } else {
                null
            }
            val reason = when {
                rawNumber.isBlank() -> "رقم مخفي أو غير معروف (وضع المفضلات)"
                !hasContactsPerm -> "إذن جهات الاتصال غير ممنوح (وضع المفضلات)"
                contactName != null -> "جهة اتصال غير مفضلة"
                else -> "رقم غير مسجل"
            }
            CallGuardPrefs.recordBlockedCall(
                context = this,
                number = rawNumber.ifBlank { "رقم غير معروف" },
                contactName = contactName,
                reason = reason,
                timestampMillis = System.currentTimeMillis()
            )
        }
    }
}
