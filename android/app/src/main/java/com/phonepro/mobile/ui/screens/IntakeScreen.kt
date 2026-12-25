package com.phonepro.mobile.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.phonepro.mobile.data.api.ApiClient
import com.phonepro.mobile.data.model.BrandDto
import com.phonepro.mobile.data.model.CreateRepairTicketRequest
import com.phonepro.mobile.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IntakeScreen(
    onTicketCreated: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val api = remember { ApiClient.getService(context) }

    var customerName by remember { mutableStateOf("") }
    var customerPhone by remember { mutableStateOf("") }
    var brands by remember { mutableStateOf<List<BrandDto>>(emptyList()) }
    var selectedBrand by remember { mutableStateOf<BrandDto?>(null) }
    var isBrandMenuOpen by remember { mutableStateOf(false) }
    var modelName by remember { mutableStateOf("") }
    var imei by remember { mutableStateOf("") }
    var color by remember { mutableStateOf("") }
    var problemDescription by remember { mutableStateOf("") }
    var estimatedCost by remember { mutableStateOf("") }
    var depositAmount by remember { mutableStateOf("") }

    var capturedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isCameraBarcodeScanning by remember { mutableStateOf(false) }
    var isSubmitting by remember { mutableStateOf(false) }
    var successTicketNumber by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    // Load brands
    LaunchedEffect(Unit) {
        try {
            val list = api.getBrands()
            brands = list
            if (list.isNotEmpty()) selectedBrand = list[0]
        } catch (_: Exception) {}
    }

    // Photo capture launcher
    val photoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicturePreview()
    ) { bitmap ->
        if (bitmap != null) {
            capturedBitmap = bitmap
        }
    }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    fun submitIntake() {
        if (customerName.isBlank() || customerPhone.isBlank() || modelName.isBlank() || problemDescription.isBlank()) {
            errorMessage = "يرجى ملء جميع الحقول الإجبارية (الاسم، الهاتف، الموديل، ووصف العطل)"
            return
        }

        isSubmitting = true
        errorMessage = null

        scope.launch {
            try {
                val req = CreateRepairTicketRequest(
                    storeId = ApiClient.getStoreId(context),
                    userId = ApiClient.getUserId(context),
                    customerName = customerName.trim(),
                    customerPhone = customerPhone.trim(),
                    brandId = selectedBrand?.id ?: "d31de1f8-03e8-4fef-b59a-7d8377dedbfc",
                    modelName = modelName.trim(),
                    color = color.trim().ifBlank { null },
                    imeiOrSerial = imei.trim().ifBlank { null },
                    passcodeOrPattern = null,
                    problemDescription = problemDescription.trim(),
                    estimatedCost = estimatedCost.toDoubleOrNull() ?: 0.0,
                    laborCost = 0.0,
                    depositAmount = depositAmount.toDoubleOrNull() ?: 0.0,
                    warrantyDays = 30
                )

                val ticket = api.createTicket(req)

                // Upload photo if captured
                capturedBitmap?.let { bmp ->
                    try {
                        val stream = ByteArrayOutputStream()
                        bmp.compress(Bitmap.CompressFormat.JPEG, 85, stream)
                        val bytes = stream.toByteArray()
                        val reqBody = bytes.toRequestBody("image/jpeg".toMediaTypeOrNull())
                        val part = MultipartBody.Part.createFormData("file", "intake_photo.jpg", reqBody)
                        api.uploadPhoto(ticket.id, part, "BEFORE_OPEN", "صورة أولية عند الاستلام")
                    } catch (_: Exception) {}
                }

                successTicketNumber = ticket.ticketNumber
                onTicketCreated(ticket.id)

                // Reset fields
                customerName = ""
                customerPhone = ""
                modelName = ""
                imei = ""
                color = ""
                problemDescription = ""
                estimatedCost = ""
                depositAmount = ""
                capturedBitmap = null

            } catch (e: Exception) {
                errorMessage = e.localizedMessage ?: "حدث خطأ أثناء حفظ التذكرة"
            } finally {
                isSubmitting = false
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
        Text(
            text = "استلام جهاز جديد في الورشة",
            style = MaterialTheme.typography.titleLarge
        )
        Text(
            text = "تسجيل فوري واستخراج رقم التذكرة مع توثيق الكاميرا",
            fontSize = 12.sp,
            color = TextSlate400
        )

        Spacer(modifier = Modifier.height(14.dp))

        // Success Dialog
        successTicketNumber?.let { num ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = SuccessGreen.copy(alpha = 0.15f)),
                border = ButtonDefaults.outlinedButtonBorder.copy(brush = androidx.compose.ui.graphics.SolidColor(SuccessGreen))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("تم استلام الجهاز بنجاح!", fontWeight = FontWeight.Bold, color = SuccessGreen, fontSize = 16.sp)
                    Text("رقم التذكرة: $num", fontWeight = FontWeight.Bold, color = Color.White, fontSize = 15.sp)
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = { successTicketNumber = null },
                        colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen, contentColor = Color.Black)
                    ) {
                        Text("استلام جهاز آخر")
                    }
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
        }

        errorMessage?.let { err ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = ErrorRed.copy(alpha = 0.2f))
            ) {
                Text(text = err, color = ErrorRed, modifier = Modifier.padding(12.dp), fontSize = 13.sp)
            }
            Spacer(modifier = Modifier.height(14.dp))
        }

        // Section 1: Customer
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text("بيانات الزبون", fontWeight = FontWeight.Bold, color = AlgerianGold, fontSize = 14.sp)
                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = customerName,
                    onValueChange = { customerName = it },
                    label = { Text("اسم ولقب الزبون *") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = customerPhone,
                    onValueChange = { customerPhone = it },
                    label = { Text("رقم هاتف الزبون *") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Section 2: Device Specs
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text("بيانات ومواصفات الجهاز", fontWeight = FontWeight.Bold, color = AlgerianGold, fontSize = 14.sp)
                Spacer(modifier = Modifier.height(8.dp))

                // Brand Picker
                ExposedDropdownMenuBox(
                    expanded = isBrandMenuOpen,
                    onExpandedChange = { isBrandMenuOpen = !isBrandMenuOpen }
                ) {
                    OutlinedTextField(
                        value = selectedBrand?.name ?: "اختر الماركة",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("الماركة") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = isBrandMenuOpen) },
                        modifier = Modifier.menuAnchor().fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = isBrandMenuOpen,
                        onDismissRequest = { isBrandMenuOpen = false }
                    ) {
                        brands.forEach { b ->
                            DropdownMenuItem(
                                text = { Text(b.name) },
                                onClick = {
                                    selectedBrand = b
                                    isBrandMenuOpen = false
                                }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = modelName,
                    onValueChange = { modelName = it },
                    label = { Text("الموديل (مثال: Galaxy S22 Ultra / iPhone 13) *") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = imei,
                    onValueChange = { imei = it },
                    label = { Text("رقم IMEI أو السيريال (اختياري)") },
                    trailingIcon = {
                        IconButton(onClick = {
                            if (hasCameraPermission) {
                                isCameraBarcodeScanning = !isCameraBarcodeScanning
                            } else {
                                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                            }
                        }) {
                            Icon(Icons.Default.QrCodeScanner, contentDescription = "مسح", tint = AlgerianGold)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                if (isCameraBarcodeScanning) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp)
                            .clip(RoundedCornerShape(8.dp))
                    ) {
                        CameraBarcodePreview { code ->
                            imei = code.filter { it.isDigit() }.ifBlank { code }
                            isCameraBarcodeScanning = false
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Section 3: Problem & Costs
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text("العطل والتكلفة", fontWeight = FontWeight.Bold, color = AlgerianGold, fontSize = 14.sp)
                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = problemDescription,
                    onValueChange = { problemDescription = it },
                    label = { Text("وصف العطل المصرح به *") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2
                )

                Spacer(modifier = Modifier.height(8.dp))

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = estimatedCost,
                        onValueChange = { estimatedCost = it },
                        label = { Text("التكلفة التقديرية (دج)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )

                    OutlinedTextField(
                        value = depositAmount,
                        onValueChange = { depositAmount = it },
                        label = { Text("العربون المدفوع (دج)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Section 4: Camera Photo
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text("صورة توثيق حالة الجهاز قبل الفك", fontWeight = FontWeight.Bold, color = AlgerianGold, fontSize = 14.sp)
                Spacer(modifier = Modifier.height(8.dp))

                capturedBitmap?.let { bmp ->
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "صورة الجهاز",
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp)
                            .clip(RoundedCornerShape(8.dp))
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }

                Button(
                    onClick = {
                        if (hasCameraPermission) {
                            photoLauncher.launch(null)
                        } else {
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = SurfaceCardElevated)
                ) {
                    Icon(Icons.Default.CameraAlt, contentDescription = null, tint = AlgerianGold)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (capturedBitmap == null) "التقاط صورة واجهة الجهاز بالكاميرا" else "إعادة التقاط الصورة")
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        Button(
            onClick = { submitIntake() },
            enabled = !isSubmitting,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = AlgerianGold, contentColor = Color.Black)
        ) {
            if (isSubmitting) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp), color = Color.Black)
            } else {
                Icon(Icons.Default.Save, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("حفظ واستخراج تذكرة الصيانة", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
