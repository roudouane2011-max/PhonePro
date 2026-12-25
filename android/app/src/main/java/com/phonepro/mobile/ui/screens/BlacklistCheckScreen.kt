package com.phonepro.mobile.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.phonepro.mobile.data.api.ApiClient
import com.phonepro.mobile.data.model.BlacklistCheckResponse
import com.phonepro.mobile.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun BlacklistCheckScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val api = remember { ApiClient.getService(context) }

    var imeiInput by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }
    var checkResult by remember { mutableStateOf<BlacklistCheckResponse?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isCameraScanning by remember { mutableStateOf(false) }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (granted) isCameraScanning = true
    }

    fun performCheck(targetImei: String) {
        val cleanImei = targetImei.trim()
        if (cleanImei.isBlank()) return
        isLoading = true
        errorMessage = null
        checkResult = null

        scope.launch {
            try {
                val resp = api.checkBlacklist(cleanImei)
                checkResult = resp
            } catch (e: Exception) {
                errorMessage = e.localizedMessage ?: "تعذر التحقق من السيرفر"
            } finally {
                isLoading = false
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
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(bottom = 12.dp)
        ) {
            Icon(Icons.Default.Security, contentDescription = null, tint = AlgerianGold, modifier = Modifier.size(28.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text(
                    text = "فحص IMEI وسجل الهواتف المسروقة",
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    text = "تحقق فوري من قائمة الهواتف المبلّغ عنها قبل الاستلام أو الشراء",
                    fontSize = 12.sp,
                    color = TextSlate400
                )
            }
        }

        if (isCameraScanning) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(280.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .border(2.dp, AlgerianGold, RoundedCornerShape(12.dp)),
                colors = CardDefaults.cardColors(containerColor = Color.Black)
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    CameraBarcodePreview { detectedCode ->
                        val digitsOnly = detectedCode.filter { it.isDigit() }
                        val code = if (digitsOnly.length >= 14) digitsOnly else detectedCode
                        imeiInput = code
                        isCameraScanning = false
                        performCheck(code)
                    }

                    IconButton(
                        onClick = { isCameraScanning = false },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(20.dp))
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "إلغاء", tint = Color.White)
                    }

                    Text(
                        text = "وجّه الكاميرا نحو باركود IMEI على العلبة أو ظهر الهاتف",
                        color = Color.White,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(8.dp)
                            .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }

        OutlinedTextField(
            value = imeiInput,
            onValueChange = { imeiInput = it },
            label = { Text("أدخل رقم IMEI (15 رقماً)") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            trailingIcon = {
                IconButton(onClick = {
                    if (hasCameraPermission) {
                        isCameraScanning = !isCameraScanning
                    } else {
                        permissionLauncher.launch(Manifest.permission.CAMERA)
                    }
                }) {
                    Icon(Icons.Default.QrCodeScanner, contentDescription = "مسح بالكاميرا", tint = AlgerianGold)
                }
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = AlgerianGold,
                unfocusedBorderColor = SurfaceCardElevated,
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White
            )
        )

        Spacer(modifier = Modifier.height(12.dp))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { performCheck(imeiInput) },
                enabled = imeiInput.isNotBlank() && !isLoading,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = AlgerianGold, contentColor = Color.Black)
            ) {
                if (isLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.Black)
                } else {
                    Icon(Icons.Default.Search, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("فحص فوري للرقم", fontWeight = FontWeight.Bold)
                }
            }

            OutlinedButton(
                onClick = {
                    if (hasCameraPermission) {
                        isCameraScanning = true
                    } else {
                        permissionLauncher.launch(Manifest.permission.CAMERA)
                    }
                },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = AlgerianGold),
                border = ButtonDefaults.outlinedButtonBorder(enabled = true).copy(brush = androidx.compose.ui.graphics.SolidColor(AlgerianGold))
            ) {
                Icon(Icons.Default.QrCodeScanner, contentDescription = null)
                Spacer(modifier = Modifier.width(4.dp))
                Text("مسح بالكاميرا")
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        errorMessage?.let { err ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = ErrorRed.copy(alpha = 0.2f)),
                border = ButtonDefaults.outlinedButtonBorder(enabled = true).copy(brush = androidx.compose.ui.graphics.SolidColor(ErrorRed))
            ) {
                Text(
                    text = "خطأ: $err",
                    color = ErrorRed,
                    modifier = Modifier.padding(14.dp),
                    fontSize = 13.sp
                )
            }
        }

        checkResult?.let { res ->
            if (res.isBlacklisted) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = ErrorRed.copy(alpha = 0.15f)),
                    border = ButtonDefaults.outlinedButtonBorder(enabled = true).copy(brush = androidx.compose.ui.graphics.SolidColor(ErrorRed))
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Warning, contentDescription = null, tint = ErrorRed, modifier = Modifier.size(28.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = "تنبيه أمني خطير: جهاز مسروق ومبحوث عنه!",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = ErrorRed
                                )
                                Text(
                                    text = "رقم IMEI: ${res.imei}",
                                    fontSize = 13.sp,
                                    color = Color.White
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        HorizontalDivider(color = ErrorRed.copy(alpha = 0.4f))
                        Spacer(modifier = Modifier.height(10.dp))

                        res.details?.let { d ->
                            Text(text = "سبب الإدراج: ${d.reason ?: "STOLEN"}", color = VerdictRedText, fontSize = 13.sp)
                            d.policeReportNumber?.let { rep ->
                                Text(text = "رقم المحضر: $rep", color = VerdictRedText, fontSize = 13.sp)
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "تحذير قانوني: يمنع منعاً باتاً شراء هذا الهاتف أو إجراء صيانة له طبقاً لأحكام القانون الجزائري المتعلقة بإخفاء أشياء مسروقة.",
                            fontSize = 11.sp,
                            color = TextSlate200
                        )
                    }
                }
            } else {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = SuccessGreen.copy(alpha = 0.15f)),
                    border = ButtonDefaults.outlinedButtonBorder(enabled = true).copy(brush = androidx.compose.ui.graphics.SolidColor(SuccessGreen))
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Security, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(28.dp))
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "الجهاز سليم وقانوني",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = SuccessGreen
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "رقم IMEI: ${res.imei}",
                                fontSize = 13.sp,
                                color = Color.White
                            )
                            Text(
                                text = "لم يتم تسجيل أي بلاغ سرقة على هذا الرقم. يمكنك استلامه أو شراؤه بأمان.",
                                fontSize = 12.sp,
                                color = VerdictGreenText
                            )
                        }
                    }
                }
            }
        }
    }
}
