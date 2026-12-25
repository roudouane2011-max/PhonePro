package com.phonepro.mobile.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Pin
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phonepro.mobile.data.api.ApiClient
import com.phonepro.mobile.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ForgotPasswordScreen(
    onBackToLogin: (String?) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var step by remember { mutableStateOf(1) }
    var email by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var infoMessage by remember { mutableStateOf<String?>(null) }

    fun sendCode() {
        if (isLoading) return
        if (email.isBlank()) {
            errorMessage = "يرجى إدخال البريد الإلكتروني."
            return
        }
        errorMessage = null
        isLoading = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                ApiClient.forgotPassword(context, email.trim())
            }
            isLoading = false
            if (result.success) {
                infoMessage = result.message
                step = 2
            } else {
                errorMessage = result.message
            }
        }
    }

    fun submitReset() {
        if (isLoading) return
        when {
            code.isBlank() -> {
                errorMessage = "يرجى إدخال رمز التحقق المرسل إلى بريدك."
                return
            }
            newPassword.length < 8 -> {
                errorMessage = "كلمة السر الجديدة يجب أن تكون 8 أحرف على الأقل."
                return
            }
            confirmPassword != newPassword -> {
                errorMessage = "كلمتا السر غير متطابقتين."
                return
            }
        }
        errorMessage = null
        isLoading = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                ApiClient.resetPassword(context, email.trim(), code.trim(), newPassword)
            }
            isLoading = false
            if (result.success) {
                onBackToLogin(result.message.ifBlank { "تم تغيير كلمة السر بنجاح. سجّل الدخول بكلمة السر الجديدة." })
            } else {
                errorMessage = result.message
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
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Email, contentDescription = null, tint = AlgerianGold, modifier = Modifier.size(24.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "استعادة كلمة السر",
                style = MaterialTheme.typography.titleLarge
            )
        }
        Text(
            text = if (step == 1) {
                "أدخل بريدك الإلكتروني وسنرسل إليك رمز تحقق (صالح 15 دقيقة)"
            } else {
                "أدخل الرمز المرسل إلى بريدك ثم اختر كلمة سر جديدة"
            },
            fontSize = 12.sp,
            color = TextSlate400
        )

        Spacer(modifier = Modifier.height(16.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                if (step == 1) {
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it },
                        label = { Text("البريد الإلكتروني") },
                        leadingIcon = { Icon(Icons.Default.Email, contentDescription = null) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Done)
                    )
                } else {
                    infoMessage?.let { msg ->
                        Text(
                            text = msg,
                            color = TextSlate300,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                    }

                    OutlinedTextField(
                        value = code,
                        onValueChange = { code = it },
                        label = { Text("رمز التحقق") },
                        leadingIcon = { Icon(Icons.Default.Pin, contentDescription = null) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next)
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = newPassword,
                        onValueChange = { newPassword = it },
                        label = { Text("كلمة السر الجديدة (8 أحرف على الأقل)") },
                        leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null) },
                        trailingIcon = {
                            IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                Icon(
                                    imageVector = if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (passwordVisible) "إخفاء كلمة السر" else "إظهار كلمة السر"
                                )
                            }
                        },
                        visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next)
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = confirmPassword,
                        onValueChange = { confirmPassword = it },
                        label = { Text("تأكيد كلمة السر الجديدة") },
                        leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null) },
                        visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done)
                    )
                }

                errorMessage?.let { msg ->
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = msg,
                        color = ErrorRed,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                Button(
                    onClick = { if (step == 1) sendCode() else submitReset() },
                    enabled = !isLoading,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = AlgerianGold, contentColor = Color.Black)
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.Black)
                    } else {
                        Text(if (step == 1) "إرسال الرمز" else "تأكيد", fontWeight = FontWeight.Bold)
                    }
                }

                if (step == 2) {
                    TextButton(
                        onClick = { sendCode() },
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Text("إعادة إرسال الرمز", color = AlgerianGold, fontSize = 13.sp)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        TextButton(
            onClick = { onBackToLogin(null) },
            modifier = Modifier.align(Alignment.CenterHorizontally)
        ) {
            Text("عودة إلى تسجيل الدخول", color = TextSlate300, fontSize = 13.sp)
        }
    }
}
