package com.example.callguard

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.ContactsContract
import android.telecom.Call
import android.telecom.CallScreeningService
import android.util.Log
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject

data class BlockedCallEntry(
    val number: String,
    val contactName: String?,
    val reason: String,
    val timestampMillis: Long
)

object CallGuardPrefs {
    const val PREFS_NAME = "callguard_prefs"
    const val KEY_FAVORITES_ONLY = "favorites_only_enabled"
    private const val KEY_BLOCKED_LOG = "blocked_call_log_json"

    fun isFavoritesOnlyEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_FAVORITES_ONLY, true)
    }

    fun setFavoritesOnlyEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_FAVORITES_ONLY, enabled)
            .apply()
    }

    fun hasContactsPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun normalizeDigits(raw: String): String = raw.filter { it.isDigit() }

    private fun candidateLookupKeys(rawNumber: String): List<String> {
        val digits = normalizeDigits(rawNumber)
        val keys = mutableListOf<String>()
        if (rawNumber.isNotBlank()) keys.add(rawNumber.trim())
        if (digits.isNotBlank() && digits !in keys) keys.add(digits)
        if (digits.startsWith("0020") && digits.length > 4) {
            val local = "0" + digits.removePrefix("0020")
            if (local !in keys) keys.add(local)
        } else if (digits.startsWith("20") && digits.length >= 12) {
            val local = "0" + digits.removePrefix("20")
            if (local !in keys) keys.add(local)
        }
        if (digits.length >= 10) {
            val last10 = digits.takeLast(10)
            if (last10 !in keys) keys.add(last10)
        }
        return keys
    }

    fun isStarredContact(context: Context, rawOrCleanNumber: String): Boolean {
        if (!hasContactsPermission(context)) return false

        val keys = candidateLookupKeys(rawOrCleanNumber)
        if (keys.isEmpty()) return false

        for (key in keys) {
            val uri = ContactsContract.PhoneLookup.CONTENT_FILTER_URI.buildUpon()
                .appendPath(key)
                .build()
            try {
                context.contentResolver.query(
                    uri,
                    arrayOf(ContactsContract.PhoneLookup.STARRED),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    val starredIdx = cursor.getColumnIndex(ContactsContract.PhoneLookup.STARRED)
                    if (starredIdx != -1) {
                        while (cursor.moveToNext()) {
                            if (cursor.getInt(starredIdx) == 1) return true
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        val digits = normalizeDigits(rawOrCleanNumber)
        if (digits.length >= 10) {
            val suffix = digits.takeLast(10)
            try {
                context.contentResolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    arrayOf(
                        ContactsContract.CommonDataKinds.Phone.NUMBER,
                        ContactsContract.CommonDataKinds.Phone.STARRED
                    ),
                    "${ContactsContract.CommonDataKinds.Phone.STARRED} = 1",
                    null,
                    null
                )?.use { cursor ->
                    val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                    val starIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.STARRED)
                    if (numIdx != -1 && starIdx != -1) {
                        while (cursor.moveToNext()) {
                            val storedDigits = normalizeDigits(cursor.getString(numIdx).orEmpty())
                            if (storedDigits.endsWith(suffix) && cursor.getInt(starIdx) == 1) {
                                return true
                            }
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        return false
    }

    fun lookupContactName(context: Context, rawOrCleanNumber: String): String? {
        if (!hasContactsPermission(context)) return null

        for (key in candidateLookupKeys(rawOrCleanNumber)) {
            val uri = ContactsContract.PhoneLookup.CONTENT_FILTER_URI.buildUpon()
                .appendPath(key)
                .build()
            try {
                context.contentResolver.query(
                    uri,
                    arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    val nameIdx = cursor.getColumnIndex(ContactsContract.PhoneLookup.DISPLAY_NAME)
                    if (nameIdx != -1 && cursor.moveToFirst()) {
                        val name = cursor.getString(nameIdx)?.trim()
                        if (!name.isNullOrEmpty()) return name
                    }
                }
            } catch (_: Exception) {
            }
        }
        return null
    }

    fun recordBlockedCall(
        context: Context,
        number: String,
        contactName: String?,
        reason: String,
        timestampMillis: Long
    ) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existingArray = try {
            JSONArray(prefs.getString(KEY_BLOCKED_LOG, "[]"))
        } catch (_: Exception) {
            JSONArray()
        }

        val item = JSONObject().apply {
            put("number", number)
            put("contactName", contactName ?: JSONObject.NULL)
            put("reason", reason)
            put("timestampMillis", timestampMillis)
        }

        val updated = JSONArray().apply {
            put(item)
            for (i in 0 until minOf(existingArray.length(), 199)) {
                put(existingArray.get(i))
            }
        }

        prefs.edit().putString(KEY_BLOCKED_LOG, updated.toString()).apply()
    }

    fun getBlockedCalls(context: Context): List<BlockedCallEntry> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_BLOCKED_LOG, "[]")
            .orEmpty()

        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    add(
                        BlockedCallEntry(
                            number = obj.optString("number", "رقم غير معروف"),
                            contactName = obj.optString("contactName").takeIf {
                                it.isNotBlank() && it != "null"
                            },
                            reason = obj.optString("reason", "محظور"),
                            timestampMillis = obj.optLong("timestampMillis", 0L)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}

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

        val isFavoriteAllowed = when {
            !favoritesOnly -> true
            !hasContactsPerm || rawNumber.isBlank() -> false
            else -> CallGuardPrefs.isStarredContact(this, rawNumber)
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
