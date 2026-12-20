fun isFavoritesOnlyEnabled(context: Context): Boolean {
    return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getBoolean(KEY_FAVORITES_ONLY, true)
}

private fun normalizeDigits(raw: String): String = raw.filter { it.isDigit() }

private fun candidateLookupKeys(rawNumber: String): List<String> {
    val digits = normalizeDigits(rawNumber)
    val list = mutableListOf<String>()
    if (rawNumber.isNotBlank()) list.add(rawNumber.trim())
    if (digits.isNotBlank() && digits !in list) list.add(digits)
    if (digits.startsWith("0020") && digits.length > 4) {
        val local = "0" + digits.removePrefix("0020")
        if (local !in list) list.add(local)
    } else if (digits.startsWith("20") && digits.length >= 12) {
        val local = "0" + digits.removePrefix("20")
        if (local !in list) list.add(local)
    }
    if (digits.length >= 10) {
        val last10 = digits.takeLast(10)
        if (last10 !in list) list.add(last10)
    }
    return list
}

fun isStarredContact(context: Context, rawOrCleanNumber: String): Boolean {
    if (!hasContactsPermission(context)) {
        return false
    }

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
