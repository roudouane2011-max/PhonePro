package com.phonepro.mobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Inventory
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phonepro.mobile.data.api.ApiClient
import com.phonepro.mobile.ui.screens.BlacklistCheckScreen
import com.phonepro.mobile.ui.screens.ForgotPasswordScreen
import com.phonepro.mobile.ui.screens.InstallmentsScreen
import com.phonepro.mobile.ui.screens.LoginScreen
import com.phonepro.mobile.ui.screens.IntakeScreen
import com.phonepro.mobile.ui.screens.KanbanScreen
import com.phonepro.mobile.ui.screens.ProductsInventoryScreen
import com.phonepro.mobile.ui.screens.SettingsScreen
import com.phonepro.mobile.ui.theme.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            PhoneProTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    MainAppNavigation()
                }
            }
        }
    }
}

enum class ScreenTab(val title: String) {
    REPAIRS("ورشة الصيانة"),
    INTAKE("استلام"),
    PRODUCTS("المخزن"),
    INSTALLMENTS("التقسيط"),
    BLACKLIST("فحص IMEI"),
    SETTINGS("الإعدادات")
}

@Composable
private fun AuthFlow(onAuthenticated: () -> Unit) {
    var showForgot by remember { mutableStateOf(false) }
    var loginMessage by remember { mutableStateOf<String?>(null) }

    if (showForgot) {
        ForgotPasswordScreen(onBackToLogin = { msg ->
            loginMessage = msg
            showForgot = false
        })
    } else {
        LoginScreen(
            onLoginSuccess = onAuthenticated,
            onForgotPassword = {
                loginMessage = null
                showForgot = true
            },
            initialMessage = loginMessage
        )
    }
}

@Composable
fun MainAppNavigation() {
    val context = LocalContext.current
    var loggedIn by remember { mutableStateOf(ApiClient.isLoggedIn(context)) }

    if (!loggedIn) {
        AuthFlow(onAuthenticated = { loggedIn = true })
        return
    }

    var currentTab by remember { mutableStateOf(ScreenTab.REPAIRS) }

    Scaffold(
        bottomBar = {
            Box(
                modifier = Modifier
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .glassmorphic(cornerRadius = 24.dp, backgroundColor = GlassNavBackground, borderColor = GoldBorderSoft)
            ) {
                NavigationBar(
                    containerColor = Color.Transparent,
                    tonalElevation = 0.dp
                ) {
                    val tabs = listOf(
                        Triple(ScreenTab.REPAIRS, Icons.Default.Build, "ورشة الصيانة"),
                        Triple(ScreenTab.INTAKE, Icons.Default.AddCircle, "استلام"),
                        Triple(ScreenTab.PRODUCTS, Icons.Default.Inventory, "المخزن"),
                        Triple(ScreenTab.INSTALLMENTS, Icons.Default.Star, "التقسيط"),
                        Triple(ScreenTab.BLACKLIST, Icons.Default.Security, "فحص IMEI"),
                        Triple(ScreenTab.SETTINGS, Icons.Default.Settings, "الإعدادات")
                    )

                    tabs.forEach { (tab, icon, _) ->
                        val isSelected = currentTab == tab
                        NavigationBarItem(
                            selected = isSelected,
                            onClick = { currentTab = tab },
                            icon = {
                                if (isSelected) {
                                    Box(
                                        modifier = Modifier
                                            .neumorphic(cornerRadius = 12.dp, baseColor = RoyalMid, elevation = 5.dp)
                                            .padding(horizontal = 12.dp, vertical = 4.dp)
                                    ) {
                                        Icon(icon, contentDescription = tab.title, tint = AlgerianGold, modifier = Modifier.size(20.dp))
                                    }
                                } else {
                                    Box(
                                        modifier = Modifier.padding(4.dp)
                                    ) {
                                        Icon(icon, contentDescription = tab.title, tint = TextSlate400, modifier = Modifier.size(20.dp))
                                    }
                                }
                            },
                            label = {
                                Text(
                                    text = tab.title,
                                    fontSize = 11.sp,
                                    fontFamily = AlmaraiFamily,
                                    color = if (isSelected) AlgerianGold else TextSlate400
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                indicatorColor = Color.Transparent
                            )
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Surface(
            modifier = Modifier.padding(innerPadding),
            color = MaterialTheme.colorScheme.background
        ) {
            when (currentTab) {
                ScreenTab.REPAIRS -> KanbanScreen(onNavigateToIntake = { currentTab = ScreenTab.INTAKE })
                ScreenTab.INTAKE -> IntakeScreen(onTicketCreated = { currentTab = ScreenTab.REPAIRS })
                ScreenTab.PRODUCTS -> ProductsInventoryScreen()
                ScreenTab.INSTALLMENTS -> InstallmentsScreen()
                ScreenTab.BLACKLIST -> BlacklistCheckScreen()
                ScreenTab.SETTINGS -> SettingsScreen(onLogout = { loggedIn = false })
            }
        }
    }
}
