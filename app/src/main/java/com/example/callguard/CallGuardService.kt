package com.example.callguard

import android.telecom.Call
import android.telecom.CallScreeningService
import android.util.Log

class CallGuardService : CallScreeningService() {

    override fun onScreenCall(callDetails: Call.Details) {
        val rawNumber = callDetails.handle?.schemeSpecificPart.orEmpty()
        val cleanNumber = normalizePhone(rawNumber)

        val blockedNumbers = loadBlockedNumbers(this)
        val blockUnknown = loadBlockUnknown(this)

        val matchesBlockedList = cleanNumber.isNotBlank() &&
            blockedNumbers.any { blocked ->
                cleanNumber == blocked ||
                    (cleanNumber.length >= 7 && blocked.length >= 7 &&
                        (cleanNumber.endsWith(blocked) || blocked.endsWith(cleanNumber)))
            }

        val isUnknownBlocked = blockUnknown &&
            cleanNumber.isNotBlank() &&
            !isNumberInContacts(this, cleanNumber)

        val shouldBlock = matchesBlockedList || isUnknownBlocked

        Log.d(
            "CallGuard",
            "Incoming raw=$rawNumber clean=$cleanNumber blockedMatch=$matchesBlockedList unknownBlocked=$isUnknownBlocked shouldBlock=$shouldBlock"
        )

        val response = CallResponse.Builder()
            .setDisallowCall(shouldBlock)
            .setRejectCall(shouldBlock)
            .setSkipCallLog(false)
            .setSkipNotification(shouldBlock)
            .build()

        respondToCall(callDetails, response)
    }
}
