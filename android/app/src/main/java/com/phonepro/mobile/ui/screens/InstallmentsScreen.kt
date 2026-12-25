package com.phonepro.mobile.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import com.phonepro.mobile.data.model.InstallmentContractDetailsDto
import com.phonepro.mobile.data.model.PayInstallmentRequest
import com.phonepro.mobile.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun InstallmentsScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var contracts by remember { mutableStateOf<List<InstallmentContractDetailsDto>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var toastMsg by remember { mutableStateOf<String?>(null) }

    fun reload() {
        scope.launch {
            loading = true
            errorMsg = null
            try {
                val storeId = ApiClient.getStoreId(context)
                contracts = ApiClient.getService(context).getInstallments(storeId)
            } catch (e: Exception) {
                errorMsg = e.message ?: "تعذر تحميل عقود التقسيط"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) { reload() }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "البيع بالتقسيط",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = AlmaraiFamily,
                color = Color.White
            )
            TextButton(onClick = { reload() }) {
                Text("تحديث", color = AlgerianGold, fontFamily = AlmaraiFamily)
            }
        }

        if (toastMsg != null) {
            Text(
                text = toastMsg!!,
                color = Color(0xFF34D399),
                fontSize = 13.sp,
                modifier = Modifier.padding(vertical = 4.dp)
            )
        }

        if (loading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = AlgerianGold)
            }
        } else if (errorMsg != null) {
            Text(text = errorMsg!!, color = Color(0xFFF87171), fontSize = 14.sp)
        } else if (contracts.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("لا توجد عقود تقسيط حالياً", color = TextSlate400, fontFamily = AlmaraiFamily)
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(contracts) { item ->
                    val c = item.contract
                    val custName = item.customer?.fullName ?: item.customer?.name ?: "زبون"
                    val nextSched = item.schedules.firstOrNull { it.status != "PAID" }
                    Card(
                        colors = CardDefaults.cardColors(containerColor = RoyalMid),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${c.contractNumber ?: "-"} • $custName",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp
                                )
                                if (c.vip) {
                                    Text(
                                        text = "★ VIP ${c.vipTier ?: ""}",
                                        color = AlgerianGold,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "المتبقي: ${c.remainingAmount} دج / الإجمالي: ${c.totalAmount} دج",
                                color = TextSlate400,
                                fontSize = 13.sp
                            )
                            if (nextSched != null) {
                                val dueRem = (nextSched.dueAmount - nextSched.paidAmount).coerceAtLeast(0.0)
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "القسط #${nextSched.installmentNo} (${nextSched.dueDate})",
                                        color = Color(0xFFFBBF24),
                                        fontSize = 12.sp
                                    )
                                    Button(
                                        onClick = {
                                            scope.launch {
                                                try {
                                                    ApiClient.getService(context).payInstallment(
                                                        c.id,
                                                        PayInstallmentRequest(nextSched.id, dueRem, "CASH")
                                                    )
                                                    toastMsg = "تم تسجيل دفع القسط بنجاح"
                                                    reload()
                                                } catch (e: Exception) {
                                                    errorMsg = e.message
                                                }
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = AlgerianGold)
                                    ) {
                                        Text("دفع ${dueRem} دج", color = Color.Black, fontSize = 12.sp)
                                    }
                                }
                            } else {
                                Text("مكتمل الدفع ✓", color = Color(0xFF34D399), fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}
