package com.example.callguard

import android.telecom.Call
import android.telecom.CallScreeningService
import android.util.Log

class CallGuardService : CallScreeningService() {

    override fun onScreenCall(callDetails: Call.Details) {
        val rawNumber = callDetails.handle?.schemeSpecificPart.orEmpty()
        val cleanNumber = rawNumber.filter { it.isDigit() }

        Log.d("CallGuard", "Incoming call: raw=$rawNumber, clean=$cleanNumber")

        val response = CallResponse.Builder()
            .setDisallowCall(false)
            .setRejectCall(false)
            .setSkipCallLog(false)
            .setSkipNotification(false)
            .build()

        respondToCall(callDetails, response)
    }
}
