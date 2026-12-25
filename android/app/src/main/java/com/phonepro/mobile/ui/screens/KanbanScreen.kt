package com.phonepro.mobile.ui.screens

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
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
import com.phonepro.mobile.data.api.ApiClient
import com.phonepro.mobile.data.model.RepairTicketDto
import com.phonepro.mobile.ui.theme.*
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KanbanScreen(
    onNavigateToIntake: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val api = remember { ApiClient.getService(context) }

    var allTickets by remember { mutableStateOf<List<RepairTicketDto>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedStatusTab by remember { mutableStateOf("ALL") }
    var activeTicketForPhoto by remember { mutableStateOf<RepairTicketDto?>(null) }

    fun loadTickets() {
        isLoading = true
        scope.launch {
            try {
                val kanbanMap = api.getKanbanTickets(ApiClient.getStoreId(context))
                val flat = kanbanMap.values.flatten()
                allTickets = flat
            } catch (_: Exception) {
            } finally {
                isLoading = false
            }
        }
    }

    LaunchedEffect(Unit) {
        loadTickets()
    }

    // Photo capture for a specific ticket in kanban
    val photoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicturePreview()
    ) { bmp ->
        if (bmp != null && activeTicketForPhoto != null) {
            val ticketId = activeTicketForPhoto!!.id
            scope.launch {
                try {
                    val stream = ByteArrayOutputStream()
                    bmp.compress(Bitmap.CompressFormat.JPEG, 85, stream)
                    val bytes = stream.toByteArray()
                    val reqBody = bytes.toRequestBody("image/jpeg".toMediaTypeOrNull())
                    val part = MultipartBody.Part.createFormData("file", "workshop_progress.jpg", reqBody)
                    api.uploadPhoto(ticketId, part, "DURING_REPAIR", "توثيق مرحلة الصيانة من الموبايل")
                } catch (_: Exception) {}
            }
        }
    }

    fun updateStatus(ticket: RepairTicketDto, newStatus: String) {
        scope.launch {
            try {
                api.updateStatus(ticket.id, mapOf("status" to newStatus))
                loadTickets()
            } catch (_: Exception) {}
        }
    }

    val tabs = listOf(
        "ALL" to "الكل",
        "IN_PROGRESS" to "قيد الصيانة",
        "READY" to "جاهز للتسليم",
        "RECEIVED" to "تم الاستلام",
        "DELIVERED" to "تم التسليم"
    )

    val filteredTickets = remember(allTickets, searchQuery, selectedStatusTab) {
        allTickets.filter { ticket ->
            val matchesTab = if (selectedStatusTab == "ALL") true else ticket.status == selectedStatusTab
            val q = searchQuery.trim().lowercase()
            val matchesQuery = if (q.isBlank()) true else {
                ticket.ticketNumber.lowercase().contains(q) ||
                (ticket.customer?.fullName ?: "").lowercase().contains(q) ||
                (ticket.customer?.phone ?: "").contains(q) ||
                (ticket.deviceModel?.modelName ?: "").lowercase().contains(q) ||
                (ticket.imeiOrSerial ?: "").contains(q)
            }
            matchesTab && matchesQuery
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SovereignDark)
    ) {
        // Top Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "ورشة الصيانة والمتابعة",
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    text = "${allTickets.size} أجهزة في السجل",
                    fontSize = 12.sp,
                    color = TextSlate400
                )
            }

            IconButton(onClick = { loadTickets() }) {
                Icon(Icons.Default.Refresh, contentDescription = "تحديث", tint = AlgerianGold)
            }
        }

        // Search Bar
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("بحث برقم التذكرة، اسم الزبون، أو الموديل...") },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = AlgerianGold) },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = AlgerianGold,
                unfocusedBorderColor = SurfaceCardElevated
            )
        )

        Spacer(modifier = Modifier.height(10.dp))

        // Status Tabs Filter
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(tabs) { (code, label) ->
                val isSelected = selectedStatusTab == code
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = if (isSelected) AlgerianGold else SurfaceCard,
                    modifier = Modifier.clickable { selectedStatusTab = code }
                ) {
                    Text(
                        text = label,
                        color = if (isSelected) Color.Black else Color.White,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Tickets List
        if (isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = AlgerianGold)
            }
        } else if (filteredTickets.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "لا توجد تذاكر مطابقة",
                    color = TextSlate500,
                    fontSize = 14.sp
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filteredTickets, key = { it.id }) { ticket ->
                    TicketCard(
                        ticket = ticket,
                        onStatusChange = { newSt -> updateStatus(ticket, newSt) },
                        onCapturePhoto = {
                            activeTicketForPhoto = ticket
                            photoLauncher.launch(null)
                        },
                        onCallClient = {
                            val ph = ticket.customer?.phone
                            if (!ph.isNullOrBlank()) {
                                val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$ph"))
                                context.startActivity(intent)
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun TicketCard(
    ticket: RepairTicketDto,
    onStatusChange: (String) -> Unit,
    onCapturePhoto: () -> Unit,
    onCallClient: () -> Unit
) {
    val statusColor = when (ticket.status) {
        "RECEIVED" -> StatusReceived
        "DIAGNOSED" -> StatusDiagnosed
        "IN_PROGRESS" -> StatusProgress
        "READY" -> StatusReady
        "DELIVERED" -> StatusDelivered
        "CANCELLED" -> StatusCancelled
        else -> TextSlate400
    }

    val statusArabic = when (ticket.status) {
        "READY" -> "جاهز للتسليم"
        "IN_PROGRESS" -> "قيد الصيانة"
        "RECEIVED" -> "تم الاستلام"
        "DIAGNOSED" -> "تم التشخيص"
        "DELIVERED" -> "تم التسليم"
        "CANCELLED" -> "ملغاة"
        else -> ticket.status
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceCard)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = ticket.ticketNumber,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    fontSize = 15.sp
                )
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = statusColor.copy(alpha = 0.2f)
                ) {
                    Text(
                        text = statusArabic,
                        color = statusColor,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            val brand = ticket.deviceBrand?.name ?: ""
            val model = ticket.deviceModel?.modelName ?: ""
            Text(
                text = "$brand $model".trim().ifBlank { "هاتف غير محدد" },
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = AlgerianGold
            )

            ticket.customer?.let { c ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(vertical = 2.dp)
                ) {
                    Text(text = "الزبون: ${c.fullName ?: "-"}", fontSize = 12.sp, color = TextSlate300)
                    Spacer(modifier = Modifier.weight(1f))
                    if (!c.phone.isNullOrBlank()) {
                        IconButton(onClick = onCallClient, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Default.Phone, contentDescription = "اتصال", tint = SuccessGreen, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            Text(
                text = "العطل: ${ticket.problemDescription ?: "غير محدد"}",
                fontSize = 12.sp,
                color = TextSlate400,
                maxLines = 2
            )

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "المبلغ: ${formatDzd(ticket.totalCost)} دج (الباقي: ${formatDzd(ticket.balanceDue)} دج)",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = SuccessGreen
                )

                IconButton(onClick = onCapturePhoto, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Default.CameraAlt, contentDescription = "صورة", tint = AlgerianGold)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = SurfaceCardElevated)
            Spacer(modifier = Modifier.height(8.dp))

            // Fast Status Progression Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                when (ticket.status) {
                    "RECEIVED" -> {
                        Button(
                            onClick = { onStatusChange("IN_PROGRESS") },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = AlgerianGold, contentColor = Color.Black)
                        ) {
                            Text("بدء الصيانة", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    "IN_PROGRESS" -> {
                        Button(
                            onClick = { onStatusChange("READY") },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen, contentColor = Color.Black)
                        ) {
                            Text("جاهز للتسليم", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    "READY" -> {
                        Button(
                            onClick = { onStatusChange("DELIVERED") },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = SurfaceCardElevated, contentColor = Color.White)
                        ) {
                            Text("تسليم الجهاز للزبون", fontSize = 12.sp)
                        }
                    }
                    else -> {}
                }
            }
        }
    }
}
