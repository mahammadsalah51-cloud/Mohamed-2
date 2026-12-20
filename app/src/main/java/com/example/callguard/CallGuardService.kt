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

        val rawNumber = callDetails.handle?.schemeSpecificPart.orEmpty()
        val favoritesOnly = CallGuardPrefs.isFavoritesOnlyEnabled(this)
        val hasContactsPerm = CallGuardPrefs.hasContactsPermission(this)

        val isAllowed = when {
            !favoritesOnly -> true
            !hasContactsPerm -> false
            else -> CallGuardPrefs.isStarredContact(this, rawNumber)
        }

        val shouldBlock = !isAllowed

        Log.d(
            "CallGuard",
            "onScreenCall num=$rawNumber favOnly=$favoritesOnly perm=$hasContactsPerm allowed=$isAllowed block=$shouldBlock"
        )

        val response = CallResponse.Builder()
            .setDisallowCall(shouldBlock)
            .setRejectCall(shouldBlock)
            .setSkipCallLog(false)
            .setSkipNotification(shouldBlock)
            .build()

        respondToCall(callDetails, response)

        if (shouldBlock) {
            val contactName = if (hasContactsPerm) {
                CallGuardPrefs.lookupContactName(this, rawNumber)
            } else {
                null
            }
            val reason = when {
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
