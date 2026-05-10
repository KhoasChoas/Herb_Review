package com.zhipu.herbreview.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ImageNotSupported
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.zhipu.herbreview.network.HerbReviewRemote

/**
 * 报错关联步骤的识图展示：有可用网络地址时用 Coil 加载，否则显示空白占位（与产品「先占位」一致）。
 */
@Composable
fun ErrorReportStepImage(
    imageUri: String?,
    modifier: Modifier = Modifier,
    contentDescription: String = "报错关联识图",
) {
    val context = LocalContext.current
    val apiBase = HerbReviewRemote.resolvedApiOrigin()
    val loadUrl = remember(imageUri, apiBase) { resolveErrorReportImageUrl(imageUri, apiBase) }
    Column(modifier = modifier.fillMaxWidth()) {
        Text("识图照片", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(4f / 3f),
            shape = RoundedCornerShape(10.dp),
            tonalElevation = 1.dp,
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        ) {
            if (loadUrl != null) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(loadUrl)
                        .crossfade(true)
                        .build(),
                    contentDescription = contentDescription,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            } else {
                Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Outlined.ImageNotSupported,
                            contentDescription = null,
                            modifier = Modifier.size(40.dp),
                            tint = MaterialTheme.colorScheme.outline,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "暂无识图照片",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

fun resolveErrorReportImageUrl(raw: String?, apiBaseUrl: String): String? {
    val u = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (u.startsWith("http://", ignoreCase = true) || u.startsWith("https://", ignoreCase = true)) {
        return u
    }
    if (u.startsWith("/")) {
        val trimmedBase = apiBaseUrl.trimEnd('/')
        val root = trimmedBase.substringBeforeLast("/api/", missingDelimiterValue = trimmedBase)
        return root + u
    }
    return null
}
