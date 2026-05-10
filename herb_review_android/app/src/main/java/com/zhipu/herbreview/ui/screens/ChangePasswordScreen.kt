package com.zhipu.herbreview.ui.screens

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.zhipu.herbreview.model.PharmacistSession
import com.zhipu.herbreview.network.HerbReviewRemote
import com.zhipu.herbreview.ui.ImeShowWhenFocusedSideEffect
import kotlinx.coroutines.launch

@Composable
fun ChangePasswordScreen(
    modifier: Modifier = Modifier,
    session: PharmacistSession,
    onBack: () -> Unit,
    /** 修改成功后退出登录，请用户用新密码重新登录 */
    onSuccessLogout: () -> Unit,
) {
    var currentPassword by rememberSaveable { mutableStateOf("") }
    var newPassword by rememberSaveable { mutableStateOf("") }
    var confirmPassword by rememberSaveable { mutableStateOf("") }
    var loading by rememberSaveable { mutableStateOf(false) }
    var errorText by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val curInteraction = remember { MutableInteractionSource() }
    val newInteraction = remember { MutableInteractionSource() }
    val confirmInteraction = remember { MutableInteractionSource() }
    ImeShowWhenFocusedSideEffect(curInteraction)
    ImeShowWhenFocusedSideEffect(newInteraction)
    ImeShowWhenFocusedSideEffect(confirmInteraction)

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, enabled = !loading) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
            Text("修改密码", style = MaterialTheme.typography.titleLarge)
        }
        Text(
            text = "${session.displayName} · 工号 ${session.employeeId}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))
        OutlinedTextField(
            value = currentPassword,
            onValueChange = { currentPassword = it; errorText = null },
            label = { Text("原密码") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            interactionSource = curInteraction,
            modifier = Modifier.fillMaxWidth(),
            enabled = !loading,
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = newPassword,
            onValueChange = { newPassword = it; errorText = null },
            label = { Text("新密码") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            interactionSource = newInteraction,
            modifier = Modifier.fillMaxWidth(),
            enabled = !loading,
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = confirmPassword,
            onValueChange = { confirmPassword = it; errorText = null },
            label = { Text("确认新密码") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            interactionSource = confirmInteraction,
            modifier = Modifier.fillMaxWidth(),
            enabled = !loading,
        )
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = {
                if (loading) return@Button
                errorText = null
                when {
                    currentPassword.isBlank() -> {
                        errorText = "请输入原密码"
                        return@Button
                    }
                    newPassword.length < 4 -> {
                        errorText = "新密码至少 4 位"
                        return@Button
                    }
                    newPassword != confirmPassword -> {
                        errorText = "两次输入的新密码不一致"
                        return@Button
                    }
                    newPassword == currentPassword -> {
                        errorText = "新密码不能与原密码相同"
                        return@Button
                    }
                }
                if (!HerbReviewRemote.isConfigured()) {
                    errorText = "API 未配置"
                    return@Button
                }
                scope.launch {
                    loading = true
                    try {
                        HerbReviewRemote.changePassword(
                            currentPassword = currentPassword,
                            newPassword = newPassword,
                            confirmNewPassword = confirmPassword,
                        )
                        HerbReviewRemote.logout()
                        onSuccessLogout()
                    } catch (e: Exception) {
                        errorText = e.message ?: "修改失败"
                    } finally {
                        loading = false
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = !loading,
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                )
            } else {
                Text("提交修改")
            }
        }
        errorText?.let {
            Spacer(Modifier.height(10.dp))
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }
}
