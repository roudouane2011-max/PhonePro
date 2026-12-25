package com.phonepro.mobile.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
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
import com.phonepro.mobile.data.model.ProductDto
import com.phonepro.mobile.ui.theme.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProductsInventoryScreen() {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var products by remember { mutableStateOf<List<ProductDto>>(emptyList()) }
    var searchQuery by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }
    var isScanning by remember { mutableStateOf(false) }

    fun loadProducts() {
        coroutineScope.launch {
            isLoading = true
            try {
                val api = ApiClient.getService(context)
                val storeId = ApiClient.getStoreId(context)
                val response = api.getProducts(storeId = storeId, size = 500)
                products = response.content
            } catch (e: Exception) {
                Toast.makeText(context, "خطأ في جلب السلع: ${e.message}", Toast.LENGTH_SHORT).show()
            } finally {
                isLoading = false
            }
        }
    }

    LaunchedEffect(Unit) {
        loadProducts()
    }

    val filteredProducts = remember(products, searchQuery) {
        if (searchQuery.isBlank()) products
        else products.filter {
            it.name.contains(searchQuery, ignoreCase = true) ||
            (it.barcode != null && it.barcode.contains(searchQuery)) ||
            (it.sku != null && it.sku.contains(searchQuery, ignoreCase = true))
        }
    }

    if (isScanning) {
        Box(modifier = Modifier.fillMaxSize()) {
            CameraBarcodePreview(
                onBarcodeDetected = { scannedCode ->
                    searchQuery = scannedCode
                    isScanning = false
                    Toast.makeText(context, "تم مسح الباركود: $scannedCode", Toast.LENGTH_SHORT).show()
                }
            )
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SovereignDark)
            .padding(16.dp)
    ) {
        // Search & Barcode Scan Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = { Text("بحث بالاسم، الباركود، أو SKU...", color = TextMuted, fontFamily = AlmaraiFamily) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = "بحث", tint = AlgerianGold) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Default.Clear, contentDescription = "مسح", tint = TextMuted)
                        }
                    }
                },
                modifier = Modifier.weight(1f),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = AlgerianGold,
                    unfocusedBorderColor = SurfaceCardElevated,
                    focusedContainerColor = SurfaceCard,
                    unfocusedContainerColor = SurfaceCard
                ),
                shape = RoundedCornerShape(12.dp)
            )

            IconButton(
                onClick = { isScanning = true },
                modifier = Modifier
                    .neumorphic(cornerRadius = 14.dp, baseColor = RoyalMid, elevation = 6.dp)
                    .size(52.dp)
            ) {
                Icon(Icons.Default.QrCodeScanner, contentDescription = "كاميرا الباركود", tint = AlgerianGold)
            }

            IconButton(
                onClick = { loadProducts() },
                modifier = Modifier
                    .neumorphic(cornerRadius = 14.dp, baseColor = SurfaceCard, elevation = 6.dp)
                    .size(52.dp)
            ) {
                Icon(Icons.Default.Refresh, contentDescription = "تحديث", tint = AlgerianGoldWarm)
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Inventory Count Summary (Glassmorphic)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .glassmorphic(cornerRadius = 14.dp, backgroundColor = GlassPanelDeep)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "إجمالي المواد: ${filteredProducts.size} من أصل ${products.size}",
                color = TextMain,
                fontSize = 13.sp,
                fontFamily = AlmaraiFamily,
                fontWeight = FontWeight.Bold
            )
            val lowStockCount = filteredProducts.count { (it.currentStock ?: 0) <= (it.minStockAlert ?: 2) }
            if (lowStockCount > 0) {
                Text(
                    text = "على وشك النفاد: $lowStockCount",
                    color = WarningAmber,
                    fontSize = 12.sp,
                    fontFamily = AlmaraiFamily,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = AlgerianGold)
            }
        } else if (filteredProducts.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = if (searchQuery.isNotEmpty()) "لا توجد نتائج مطابقة للبحث." else "المخزن فارغ حالياً.",
                    color = TextMuted,
                    fontFamily = AlmaraiFamily
                )
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(filteredProducts) { item ->
                    ProductCard(item)
                }
            }
        }
    }
}

@Composable
fun ProductCard(product: ProductDto) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .glassmorphic(cornerRadius = 16.dp, backgroundColor = GlassPanel, borderColor = GoldBorderFaint)
            .padding(14.dp)
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = product.name,
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = AlmaraiFamily
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "الباركود: ${product.barcode ?: "بدون"} | SKU: ${product.sku ?: "بدون"}",
                        color = TextMuted,
                        fontSize = 11.sp,
                        fontFamily = AlmaraiFamily
                    )
                }

                val stock = product.currentStock ?: 0
                val minAlert = product.minStockAlert ?: 2
                val stockText = if (stock <= 0) ErrorRed else if (stock <= minAlert) WarningAmber else SuccessGreen
                val badgeBase = if (stock <= 0) BadgeRedBg else if (stock <= minAlert) BadgeAmberBg else BadgeGreenBg

                Box(
                    modifier = Modifier
                        .neumorphic(cornerRadius = 8.dp, baseColor = badgeBase, elevation = 3.dp)
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = "الكمية: $stock",
                        color = stockText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = AlmaraiFamily
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = SurfaceCardElevated.copy(alpha = 0.5f))
            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "سعر الشراء: ${formatDzd(product.purchasePrice)} دج",
                    color = TextMuted,
                    fontSize = 12.sp,
                    fontFamily = AlmaraiFamily
                )
                Text(
                    text = "سعر التجزئة: ${formatDzd(product.retailPrice)} دج",
                    color = AlgerianGold,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = AlmaraiFamily
                )
            }
        }
    }
}
