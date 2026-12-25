package com.phonepro.mobile.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExitToApp
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phonepro.mobile.data.api.ApiClient
import com.phonepro.mobile.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(onLogout: () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var baseUrlInput by remember { mutableStateOf(ApiClient.getBaseUrl(context)) }
    var storeIdInput by remember { mutableStateOf(ApiClient.getStoreId(context)) }

    var isTestingConnection by remember { mutableStateOf(false) }
    var pingResult by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    fun testConnection() {
        isTestingConnection = true
        pingResult = null
        scope.launch {
            try {
                val api = ApiClient.getService(context)
                val health = api.checkHealth()
                if (health.status.equals("UP", ignoreCase = true)) {
                    pingResult = true to "متصل بنجاح! السيرفر يعمل والمزامنة مفعلة."
                } else {
                    pingResult = false to "السيرفر استجاب لكن حالته: ${health.status}"
                }
            } catch (e: Exception) {
                pingResult = false to (e.localizedMessage ?: "فشل الاتصال بالسيرفر")
            } finally {
                isTestingConnection = false
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SovereignDark)
            .padding(16.dp)
            .verticalScroll(rememberScrollState())
    ) {
        // Signed-in user card + logout
        val fullName = ApiClient.getFullName(context)
        val username = ApiClient.getUsername(context)
        val storeName = ApiClient.getStoreName(context)
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Person, contentDescription = null, tint = AlgerianGold, modifier = Modifier.size(28.dp))
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = fullName.ifBlank { username },
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        if (username.isNotBlank()) {
                            Text(text = username, fontSize = 12.sp, color = TextSlate400)
                        }
                        if (storeName.isNotBlank()) {
                            Text(text = storeName, fontSize = 12.sp, color = TextSlate400)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedButton(
                    onClick = {
                        ApiClient.clearSession(context)
                        onLogout()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = ErrorRed)
                ) {
                    Icon(Icons.Default.ExitToApp, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("تسجيل الخروج", fontSize = 12.sp)
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Settings, contentDescription = null, tint = AlgerianGold, modifier = Modifier.size(24.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "إعدادات الاتصال بالسيرفر",
                style = MaterialTheme.typography.titleLarge
            )
        }
        Text(
            text = "تهيئة اتصال التطبيق بالسيرفر السحابي أو الشبكة المحلية للورشة",
            fontSize = 12.sp,
            color = TextSlate400
        )

        Spacer(modifier = Modifier.height(16.dp))

        // Connection Presets
        Text("الخيارات السريعة لعنوان السيرفر:", fontWeight = FontWeight.Bold, color = Color.White, fontSize = 13.sp)
        Spacer(modifier = Modifier.height(8.dp))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    baseUrlInput = ApiClient.DEFAULT_TUNNEL_URL
                    ApiClient.setBaseUrl(context, baseUrlInput)
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = AlgerianGold)
            ) {
                Icon(Icons.Default.Cloud, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("نفق كلاودفلار", fontSize = 11.sp)
            }

            OutlinedButton(
                onClick = {
                    baseUrlInput = "http://192.168.100.46:8095/"
                    ApiClient.setBaseUrl(context, baseUrlInput)
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = SuccessGreen)
            ) {
                Icon(Icons.Default.Lan, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("واي فاي محلي", fontSize = 11.sp)
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                OutlinedTextField(
                    value = baseUrlInput,
                    onValueChange = {
                        baseUrlInput = it
                        ApiClient.setBaseUrl(context, it)
                    },
                    label = { Text("رابط السيرفر الأساسي") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = storeIdInput,
                    onValueChange = {
                        storeIdInput = it
                        ApiClient.setStoreId(context, it)
                    },
                    label = { Text("معرف المحل") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                Spacer(modifier = Modifier.height(14.dp))

                Button(
                    onClick = { testConnection() },
                    enabled = !isTestingConnection,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = AlgerianGold, contentColor = Color.Black)
                ) {
                    if (isTestingConnection) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.Black)
                    } else {
                        Text("فحص الاتصال بالسيرفر الآن", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        pingResult?.let { (success, msg) ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (success) SuccessGreen.copy(alpha = 0.15f) else ErrorRed.copy(alpha = 0.15f)
                ),
                border = ButtonDefaults.outlinedButtonBorder.copy(
                    brush = androidx.compose.ui.graphics.SolidColor(if (success) SuccessGreen else ErrorRed)
                )
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (success) Icons.Default.CheckCircle else Icons.Default.Error,
                        contentDescription = null,
                        tint = if (success) SuccessGreen else ErrorRed,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = msg,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
