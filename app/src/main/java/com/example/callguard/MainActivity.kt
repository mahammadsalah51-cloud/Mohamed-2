package com.example.callguard

import android.Manifest
import android.app.Activity
import android.app.role.RoleManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class BlockedCallRecord(
    val id: String,
    val number: String,
    val contactName: String?,
    val reason: String,
    val timestampMillis: Long
)

private const val PREFS_NAME = "callguard_prefs"
private const val KEY_FAVORITES_ONLY = "favorites_only_enabled"
private const val KEY_BLOCKED_LOG = "blocked_calls_log_json"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val darkScheme = darkColorScheme(
                primary = MaterialTheme.colorScheme.primary
            )
            MaterialTheme(colorScheme = darkScheme) {
                CallGuardApp()
            }
        }
    }
}

fun hasContactsPermission(context: Context): Boolean {
    return ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.READ_CONTACTS
    ) == PackageManager.PERMISSION_GRANTED
}

fun isCallScreeningRoleHeld(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
    val roleManager = context.getSystemService(Context.ROLE_SERVICE) as? RoleManager ?: return false
    return roleManager.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)
}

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

fun lookupContactName(context: Context, rawOrCleanNumber: String): String? {
    val cleanNumber = rawOrCleanNumber.filter { it.isDigit() }
    val lookupKey = if (cleanNumber.isNotBlank()) cleanNumber else rawOrCleanNumber
    if (lookupKey.isBlank() || !hasContactsPermission(context)) return null

    val uri = ContactsContract.PhoneLookup.CONTENT_FILTER_URI.buildUpon()
        .appendPath(lookupKey)
        .build()

    return try {
        context.contentResolver.query(
            uri,
            arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            val nameIdx = cursor.getColumnIndex(ContactsContract.PhoneLookup.DISPLAY_NAME)
            if (nameIdx != -1 && cursor.moveToFirst()) {
                cursor.getString(nameIdx)
            } else {
                null
            }
        }
    } catch (_: Exception) {
        null
    }
}

fun isStarredContact(context: Context, rawOrCleanNumber: String): Boolean {
    val cleanNumber = rawOrCleanNumber.filter { it.isDigit() }
    val lookupKey = if (cleanNumber.isNotBlank()) cleanNumber else rawOrCleanNumber
    if (lookupKey.isBlank()) return false

    if (!hasContactsPermission(context)) {
        // أمان: لو الإذن غير ممنوح لا نحجب المكالمة حتى يُمنح الإذن
        return true
    }

    val uri = ContactsContract.PhoneLookup.CONTENT_FILTER_URI.buildUpon()
        .appendPath(lookupKey)
        .build()

    return try {
        context.contentResolver.query(
            uri,
            arrayOf(ContactsContract.PhoneLookup.STARRED),
            null,
            null,
            null
        )?.use { cursor ->
            val starredIndex = cursor.getColumnIndex(ContactsContract.PhoneLookup.STARRED)
            if (starredIndex == -1) return@use false
            while (cursor.moveToNext()) {
                if (cursor.getInt(starredIndex) == 1) {
                    return@use true
                }
            }
            false
        } ?: false
    } catch (_: Exception) {
        false
    }
}

fun loadBlockedCalls(context: Context): List<BlockedCallRecord> {
    val rawJson = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getString(KEY_BLOCKED_LOG, "[]") ?: "[]"

    return try {
        val arr = JSONArray(rawJson)
        val result = mutableListOf<BlockedCallRecord>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            result.add(
                BlockedCallRecord(
                    id = obj.optString("id", "$i"),
                    number = obj.optString("number", "غير معروف"),
                    contactName = obj.optString("contactName", "").ifBlank { null },
                    reason = obj.optString("reason", "محظور"),
                    timestampMillis = obj.optLong("timestampMillis", 0L)
                )
            )
        }
        result.sortedByDescending { it.timestampMillis }
    } catch (_: Exception) {
        emptyList()
    }
}

private fun saveBlockedCalls(context: Context, records: List<BlockedCallRecord>) {
    val arr = JSONArray()
    records.take(300).forEach { item ->
        val obj = JSONObject().apply {
            put("id", item.id)
            put("number", item.number)
            put("contactName", item.contactName ?: "")
            put("reason", item.reason)
            put("timestampMillis", item.timestampMillis)
        }
        arr.put(obj)
    }
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putString(KEY_BLOCKED_LOG, arr.toString())
        .apply()
}

fun recordBlockedCall(
    context: Context,
    number: String,
    contactName: String?,
    reason: String,
    timestampMillis: Long
) {
    val current = loadBlockedCalls(context).toMutableList()
    current.add(
        0,
        BlockedCallRecord(
            id = "${timestampMillis}_${current.size}",
            number = number,
            contactName = contactName,
            reason = reason,
            timestampMillis = timestampMillis
        )
    )
    saveBlockedCalls(context, current)
}

fun clearBlockedCalls(context: Context) {
    saveBlockedCalls(context, emptyList())
}

fun deleteBlockedCallById(context: Context, id: String): List<BlockedCallRecord> {
    val updated = loadBlockedCalls(context).filterNot { it.id == id }
    saveBlockedCalls(context, updated)
    return updated
}

private fun formatTimestamp(millis: Long): String {
    if (millis <= 0L) return ""
    val formatter = SimpleDateFormat("dd/MM/yyyy • hh:mm a", Locale.getDefault())
    return formatter.format(Date(millis))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CallGuardApp() {
    val context = LocalContext.current
    val activity = context as? Activity

    var selectedTab by remember { mutableIntStateOf(0) }
    var isRoleHeld by remember { mutableStateOf(isCallScreeningRoleHeld(context)) }
    var hasContactsPerm by remember { mutableStateOf(hasContactsPermission(context)) }
    var favoritesOnly by remember { mutableStateOf(isFavoritesOnlyEnabled(context)) }
    var blockedCalls by remember { mutableStateOf(loadBlockedCalls(context)) }
    var statusMessage by remember { mutableStateOf("") }

    val roleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        isRoleHeld = isCallScreeningRoleHeld(context)
        statusMessage = if (isRoleHeld) {
            "تم تفعيل خدمة فحص المكالمات بنجاح"
        } else {
            "لم يتم منح صلاحية فحص المكالمات بعد"
        }
    }

    val contactsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasContactsPerm = granted
        statusMessage = if (granted) {
            "تم منح صلاحية جهات الاتصال للتعرف على المفضلة"
        } else {
            "يلزم إذن جهات الاتصال لمعرفة أرقام المفضلة بدقة"
        }
    }

    LaunchedEffect(Unit, selectedTab) {
        isRoleHeld = isCallScreeningRoleHeld(context)
        hasContactsPerm = hasContactsPermission(context)
        favoritesOnly = isFavoritesOnlyEnabled(context)
        blockedCalls = loadBlockedCalls(context)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = if (selectedTab == 0) "حامي المكالمات" else "سجل المكالمات المحجوبة",
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (isRoleHeld && favoritesOnly) {
                                "الوضع النشط: المفضلات فقط"
                            } else if (isRoleHeld) {
                                "الخدمة مفعلة • وضع المفضلات متوقف"
                            } else {
                                "الخدمة غير مفعلة بعد"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(
                                    if (selectedTab == 0) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                        )
                    },
                    label = { Text("الحماية") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = {
                        blockedCalls = loadBlockedCalls(context)
                        selectedTab = 1
                    },
                    icon = {
                        BadgedBox(
                            badge = {
                                if (blockedCalls.isNotEmpty()) {
                                    Badge { Text(blockedCalls.size.toString()) }
                                }
                            }
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (selectedTab == 1) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                            )
                        }
                    },
                    label = { Text("المحظورة") }
                )
            }
        }
    ) { innerPadding ->
        if (selectedTab == 0) {
            ProtectionDashboardTab(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                isRoleHeld = isRoleHeld,
                hasContactsPerm = hasContactsPerm,
                favoritesOnly = favoritesOnly,
                blockedCount = blockedCalls.size,
                statusMessage = statusMessage,
                onActivateRole = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && activity != null) {
                        val roleManager = context.getSystemService(Context.ROLE_SERVICE) as RoleManager
                        if (!roleManager.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)) {
                            roleLauncher.launch(
                                roleManager.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING)
                            )
                        } else {
                            isRoleHeld = true
                            statusMessage = "الخدمة مفعلة بالفعل"
                        }
                    }
                },
                onRequestContactsPerm = {
                    contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
                },
                onToggleFavoritesOnly = { enabled ->
                    favoritesOnly = enabled
                    setFavoritesOnlyEnabled(context, enabled)
                    statusMessage = if (enabled) {
                        "تم تشغيل وضع المفضلات فقط"
                    } else {
                        "تم إيقاف وضع المفضلات فقط"
                    }
                },
                onOpenBlockedLog = {
                    blockedCalls = loadBlockedCalls(context)
                    selectedTab = 1
                }
            )
        } else {
            BlockedCallsLogTab(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                records = blockedCalls,
                onRefresh = {
                    blockedCalls = loadBlockedCalls(context)
                },
                onClearAll = {
                    clearBlockedCalls(context)
                    blockedCalls = emptyList()
                },
                onDeleteItem = { id ->
                    blockedCalls = deleteBlockedCallById(context, id)
                }
            )
        }
    }
}

@Composable
private fun ProtectionDashboardTab(
    modifier: Modifier = Modifier,
    isRoleHeld: Boolean,
    hasContactsPerm: Boolean,
    favoritesOnly: Boolean,
    blockedCount: Int,
    statusMessage: String,
    onActivateRole: () -> Unit,
    onRequestContactsPerm: () -> Unit,
    onToggleFavoritesOnly: (Boolean) -> Unit,
    onOpenBlockedLog: () -> Unit
) {
    Column(
        modifier = modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (isRoleHeld) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                }
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(
                                if (isRoleHeld) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.error
                            )
                    )
                    Text(
                        text = if (isRoleHeld) "حالة الخدمة: مفعّلة" else "حالة الخدمة: غير مفعّلة",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                }

                Text(
                    text = "تصل مكالمات جهات الاتصال المفضلة فقط بشكل طبيعي، ويتم حجب باقي المكالمات وتسجيلها في شاشة (المحظورة).",
                    style = MaterialTheme.typography.bodyMedium
                )

                Button(
                    onClick = onActivateRole,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(
                        text = if (isRoleHeld) "الخدمة مفعّلة كفاحص مكالمات" else "تفعيل خدمة فحص المكالمات",
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                }
            }
        }

        Card(
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "السماح للمفضلات فقط",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "حجب جميع الأرقام غير المميزة بنجمة في المفضلة",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = favoritesOnly,
                        onCheckedChange = onToggleFavoritesOnly
                    )
                }

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "إذن جهات الاتصال",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (hasContactsPerm) {
                                "ممنوح — يتم التعرف على الأسماء والمفضلة"
                            } else {
                                "مطلوب لمعرفة أرقام المفضلة ومنع الحجب العشوائي"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    OutlinedButton(onClick = onRequestContactsPerm) {
                        Text(if (hasContactsPerm) "ممنوح" else "منح الإذن")
                    }
                }
            }
        }

        Card(
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "المكالمات المحجوبة المسجلة",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "$blockedCount مكالمة محفوظة في السجل",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                FilledTonalButton(onClick = onOpenBlockedLog) {
                    Text("عرض السجل")
                }
            }
        }

        if (statusMessage.isNotBlank()) {
            Text(
                text = statusMessage,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun BlockedCallsLogTab(
    modifier: Modifier = Modifier,
    records: List<BlockedCallRecord>,
    onRefresh: () -> Unit,
    onClearAll: () -> Unit,
    onDeleteItem: (String) -> Unit
) {
    Column(
        modifier = modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "من حاول الاتصال (${records.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onRefresh) {
                    Text("تحديث")
                }
                if (records.isNotEmpty()) {
                    Button(
                        onClick = onClearAll,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Text("مسح الكل")
                    }
                }
            }
        }

        if (records.isEmpty()) {
            Card(
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "لا توجد مكالمات محجوبة مسجلة حالياً",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "أي مكالمة تُحجب أثناء تفعيل الخدمة ستظهر هنا بالرقم والوقت.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(records, key = { it.id }) { item ->
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = item.contactName ?: item.number,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                if (item.contactName != null) {
                                    Text(
                                        text = item.number,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = "${item.reason} • ${formatTimestamp(item.timestampMillis)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }

                            TextButton(onClick = { onDeleteItem(item.id) }) {
                                Text("حذف")
                            }
                        }
                    }
                }
            }
        }
    }
}
