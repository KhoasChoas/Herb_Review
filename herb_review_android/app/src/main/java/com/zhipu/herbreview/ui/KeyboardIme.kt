package com.zhipu.herbreview.ui

import android.app.Activity
import android.content.Context
import android.view.View
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import kotlinx.coroutines.yield

private fun postShowIme(context: Context, anchor: View) {
    val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
    anchor.post {
        val activity = context as? Activity
        val target: View = activity?.currentFocus?.takeIf { it.windowToken != null } ?: anchor
        if (!imm.showSoftInput(target, InputMethodManager.SHOW_IMPLICIT)) {
            anchor.postDelayed({
                val retry = activity?.currentFocus?.takeIf { it.windowToken != null } ?: anchor
                imm.showSoftInput(retry, InputMethodManager.SHOW_IMPLICIT)
            }, 120L)
        }
        val window = activity?.window ?: return@post
        runCatching {
            WindowCompat.getInsetsController(window, anchor)
                .show(WindowInsetsCompat.Type.ime())
        }
    }
}

/**
 * 与 [OutlinedTextField] 的 [interactionSource] 成对使用：在 TextField 真正获得焦点后请求 IME。
 * 比外层 [Modifier.onFocusChanged] 更可靠（修饰符链未必接到 TextField 焦点）。
 */
@Composable
fun ImeShowWhenFocusedSideEffect(interactionSource: MutableInteractionSource) {
    val focused by interactionSource.collectIsFocusedAsState()
    val view = LocalView.current
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(focused) {
        if (!focused) return@LaunchedEffect
        yield()
        keyboard?.show()
        postShowIme(context, view)
    }
}

/**
 * 获得焦点时请求显示软键盘（备用路径；优先与 [ImeShowWhenFocusedSideEffect] + [interactionSource] 同用）。
 */
fun Modifier.showSoftwareKeyboardWhenFocused(): Modifier = composed {
    val view = LocalView.current
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    Modifier.onFocusChanged { state ->
        if (!state.isFocused) return@onFocusChanged
        keyboard?.show()
        postShowIme(context, view)
    }
}
