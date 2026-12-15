package com.example.callguard

import android.Manifest
import android.app.Activity
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                CallGuardScreen()
            }
        }
    }
}

private const val PREFS_NAME = "callguard_prefs"
private const val KEY_BLOCKED_NUMBERS = "blocked_numbers"
private const val KEY_BLOCK_UNKNOWN = "block_unknown"

fun normalizePhone(input: String): String = input.filter { it.isDigit() }

fun loadBlockedNumbers(context: Context): Set<String> {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    return prefs.getStringSet(KEY_BLOCKED_NUMBERS, emptySet())?.toSet() ?: emptySet()
}

fun saveBlockedNumbers(context: Context, numbers: Set<String>) {
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putStringSet(KEY_BLOCKED_NUMBERS, numbers)
        .apply()
}

fun loadBlockUnknown(context: Context): Boolean {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    return prefs.getBoolean(KEY_BLOCK_UNKNOWN, false)
}

fun saveBlockUnknown(context: Context, enabled: Boolean) {
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putBoolean(KEY_BLOCK_UNKNOWN, enabled)
        .apply()
}

fun isNumberInContacts(context: Context, cleanNumber: String): Boolean {
    if (cleanNumber.isBlank()) return false
    val hasPermission = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.READ_CONTACTS
    ) == PackageManager.PERMISSION_GRANTED
    if (!hasPermission) return true // احتياطياً لا نحجب إذا لم تُمنح الصلاحية

    val uri = ContactsContract.PhoneLookup.CONTENT_FILTER_URI.buildUpon()
        .appendPath(cleanNumber)
        .build()

    return try {
        context.contentResolver.query(
            uri,
            arrayOf(ContactsContract.PhoneLookup._ID),
            null,
            null,
            null
        )?.use { cursor ->
            cursor.moveToFirst()
        } ?: false
    } catch (_: Exception) {
        false
    }
}

fun isCallScreeningRoleHeld(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
    val roleManager = context.getSystemService(Context.ROLE_SERVICE) as? RoleManager ?: return false
    return roleManager.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)
}

@Composable
fun CallGuardScreen() {
    val context = LocalContext.current
    val activity = context as? Activity

    var isRoleHeld by remember { mutableStateOf(isCallScreeningRoleHeld(context)) }
    var blockUnknown by remember { mutableStateOf(loadBlockUnknown(context)) }
    var blockedList by remember { mutableStateOf(loadBlockedNumbers(context).toList().sorted()) }
    var numberInput by remember { mutableStateOf("") }
    var statusMessage by remember { mutableStateOf("") }

    val roleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        isRoleHeld = isCallScreeningRoleHeld(context)
        statusMessage = if (isRoleHeld) {
            "تم تفعيل خدمة حجب المكالمات بنجاح"
        } else {
            "لم يتم منح صلاحية فحص المكالمات بعد"
        }
    }

    val contactsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            blockUnknown = true
            saveBlockUnknown(context, true)
            statusMessage = "تم تفعيل حجب الأرقام غير المسجلة"
        } else {
            statusMessage = "يلزم إذن جهات الاتصال للتحقق من الأرقام المسجلة"
        }
    }

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "حامي المكالمات (CallGuard)",
                style = MaterialTheme.typography.headlineSmall
            )

            Card(
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (isRoleHeld) {
                            "الحالة: مفعّل كخدمة فحص مكالمات"
                        } else {
                            "الحالة: غير مفعّل بعد — اضغط لتفعيل الخدمة"
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )

                    Button(
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && activity != null) {
                                val roleManager = context.getSystemService(Context.ROLE_SERVICE) as RoleManager
                                if (!roleManager.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)) {
                                    val intent = roleManager.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING)
                                    roleLauncher.launch(intent)
                                } else {
                                    isRoleHeld = true
                                    statusMessage = "الخدمة مفعلة بالفعل"
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("تفعيل خدمة فحص المكالمات")
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "حجب الأرقام غير المسجلة في جهات الاتصال",
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = blockUnknown,
                    onCheckedChange = { checked ->
                        if (checked) {
                            val hasPerm = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.READ_CONTACTS
                            ) == PackageManager.PERMISSION_GRANTED
                            if (hasPerm) {
                                blockUnknown = true
                                saveBlockUnknown(context, true)
                            } else {
                                contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
                            }
                        } else {
                            blockUnknown = false
                            saveBlockUnknown(context, false)
                        }
                    }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = numberInput,
                    onValueChange = { numberInput = it },
                    label = { Text("إضافة رقم محظور") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        val clean = normalizePhone(numberInput)
                        if (clean.length >= 4) {
                            val updated = loadBlockedNumbers(context) + clean
                            saveBlockedNumbers(context, updated)
                            blockedList = updated.toList().sorted()
                            numberInput = ""
                            statusMessage = "تمت إضافة الرقم: $clean"
                        } else {
                            statusMessage = "أدخل رقماً صحيحاً"
                        }
                    }
                ) {
                    Text("إضافة")
                }
            }

            if (statusMessage.isNotBlank()) {
                Text(
                    text = statusMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Text(
                text = "الأرقام المحظورة (${blockedList.size}):",
                style = MaterialTheme.typography.titleMedium
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(blockedList) { num ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(text = num)
                            TextButton(
                                onClick = {
                                    val updated = loadBlockedNumbers(context) - num
                                    saveBlockedNumbers(context, updated)
                                    blockedList = updated.toList().sorted()
                                    statusMessage = "تم حذف الرقم: $num"
                                }
                            ) {
                                Text("حذف")
                            }
                        }
                    }
                }
            }
        }
    }
}
