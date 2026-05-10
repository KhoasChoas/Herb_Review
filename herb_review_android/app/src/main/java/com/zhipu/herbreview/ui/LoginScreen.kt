package com.zhipu.herbreview.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import android.content.res.Configuration
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.zhipu.herbreview.R
import com.zhipu.herbreview.model.PharmacistSession
import com.zhipu.herbreview.network.HerbReviewRemote
import com.zhipu.herbreview.ui.theme.HerbReviewTheme
import kotlinx.coroutines.launch

/** 顶图区域高度：医院标识叠放在此区域内 */
private val LoginHeaderHeight = 236.dp

@Composable
fun LoginScreen(
    onLoggedIn: (PharmacistSession) -> Unit,
) {
    // 登录页固定为浅色视觉（与浅色模式一致），不受系统/应用深色主题影响
    HerbReviewTheme(darkTheme = false) {
        LoginScreenContent(onLoggedIn = onLoggedIn)
    }
}

@Composable
private fun LoginScreenContent(
    onLoggedIn: (PharmacistSession) -> Unit,
) {
    var employeeId by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var loading by rememberSaveable { mutableStateOf(false) }
    var errorText by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val employeeInteraction = remember { MutableInteractionSource() }
    val passwordInteraction = remember { MutableInteractionSource() }
    ImeShowWhenFocusedSideEffect(employeeInteraction)
    ImeShowWhenFocusedSideEffect(passwordInteraction)

    val pageBg = MaterialTheme.colorScheme.background
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(pageBg),
    ) {
        Image(
            painter = painterResource(R.drawable.brand_foot_bg),
            contentDescription = null,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(160.dp),
            contentScale = ContentScale.Crop,
        )
        Column(Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(LoginHeaderHeight),
            ) {
                Image(
                    painter = painterResource(R.drawable.brand_top_bg),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
                Image(
                    painter = painterResource(R.drawable.hospital_brand_logo),
                    contentDescription = stringResource(R.string.hospital_brand_image_description),
                    modifier = Modifier
                        .fillMaxWidth(0.9f)
                        .height(78.dp)
                        .align(Alignment.Center)
                        .padding(horizontal = 12.dp),
                    contentScale = ContentScale.Fit,
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color.Black,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "请输入账号密码登录",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(24.dp))
                OutlinedTextField(
                    value = employeeId,
                    onValueChange = { employeeId = it },
                    label = { Text("工号") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                    interactionSource = employeeInteraction,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("密码") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    interactionSource = passwordInteraction,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = {
                        if (loading) return@Button
                        val eid = employeeId.trim()
                        if (eid.isBlank() || password.isBlank()) {
                            errorText = "请输入工号和密码"
                            return@Button
                        }
                        if (!HerbReviewRemote.isConfigured()) {
                            errorText = "API 未配置，无法登录"
                            return@Button
                        }
                        scope.launch {
                            loading = true
                            errorText = null
                            try {
                                val s = HerbReviewRemote.loginWithPassword(eid, password)
                                onLoggedIn(s)
                            } catch (e: Exception) {
                                errorText = e.message ?: "登录失败"
                            } finally {
                                loading = false
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !loading,
                ) {
                    if (loading) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Text("登录")
                    }
                }
                errorText?.let {
                    Spacer(Modifier.height(10.dp))
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Preview(showBackground = true, showSystemUi = true, name = "Login Light")
@Composable
private fun LoginScreenPreview() {
    HerbReviewTheme {
        LoginScreen(onLoggedIn = {})
    }
}

@Preview(
    showBackground = true,
    showSystemUi = true,
    name = "Login outer dark — UI stays light",
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun LoginScreenDarkPreview() {
    HerbReviewTheme(darkTheme = true) {
        LoginScreen(onLoggedIn = {})
    }
}
