package com.example.ui.components

import android.view.ViewGroup
import android.webkit.WebView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.GppBad
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.browser.PageErrorInfo
import com.example.browser.SslErrorKind
import com.example.browser.SslFailureInfo
import com.example.browser.UrlUtils
import com.example.data.db.BookmarkEntity
import com.example.data.db.TabEntity
import com.example.ui.TabLiveState

@Composable
fun WebContentViewport(
    activeTab: TabEntity?,
    liveState: TabLiveState,
    bookmarks: List<BookmarkEntity>,
    isProtectionActive: Boolean,
    webViewProvider: (TabEntity) -> WebView,
    onSubmitQuery: (String) -> Unit,
    onOpenUrl: (String) -> Unit,
    onOpenLibrary: () -> Unit,
    onImportZip: () -> Unit,
    onQuickConverter: () -> Unit,
    onRecoverFromSslError: () -> Unit,
    onRetryPage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds(),
    ) {
        if (activeTab == null || UrlUtils.isHomeUrl(activeTab.url)) {
            StartPage(
                bookmarks = bookmarks,
                isProtectionActive = isProtectionActive,
                onSubmitQuery = onSubmitQuery,
                onOpenUrl = onOpenUrl,
                onOpenLibrary = onOpenLibrary,
                onImportZip = onImportZip,
                onQuickConverter = onQuickConverter,
            )
        } else {
            key(activeTab.id) {
                AndroidView(
                    factory = {
                        val webView = webViewProvider(activeTab)
                        (webView.parent as? ViewGroup)?.removeView(webView)
                        webView
                    },
                    update = { webView ->
                        if (webView.parent == null) {
                            // Attached by AndroidView
                        }
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .clipToBounds()
                        .testTag("webview_viewport"),
                )
            }

            if (liveState.sslFailure != null) {
                SslErrorOverlay(
                    info = liveState.sslFailure,
                    onGoSafeBack = onRecoverFromSslError,
                )
            } else if (liveState.pageError != null) {
                PageErrorOverlay(
                    info = liveState.pageError,
                    onRetry = onRetryPage,
                )
            }
        }
    }
}

@Composable
private fun SslErrorOverlay(
    info: SslFailureInfo,
    onGoSafeBack: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier
            .fillMaxSize()
            .testTag("ssl_error_overlay"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 440.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.size(68.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.GppBad,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(36.dp),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(18.dp))
                Text(
                    text = stringResource(R.string.ssl_error_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.ssl_error_message, info.host),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(10.dp))
                val reasonText = when (info.kind) {
                    SslErrorKind.EXPIRED -> stringResource(R.string.ssl_error_reason_expired)
                    SslErrorKind.UNTRUSTED -> stringResource(R.string.ssl_error_reason_untrusted)
                    SslErrorKind.ID_MISMATCH -> stringResource(R.string.ssl_error_reason_mismatch)
                    SslErrorKind.INVALID -> stringResource(R.string.ssl_error_reason_invalid)
                }
                Text(
                    text = reasonText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(24.dp))
                Button(
                    onClick = onGoSafeBack,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                    ),
                    modifier = Modifier.testTag("ssl_safe_back_button"),
                ) {
                    Text(text = stringResource(R.string.ssl_error_back))
                }
            }
        }
    }
}

@Composable
private fun PageErrorOverlay(
    info: PageErrorInfo,
    onRetry: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier
            .fillMaxSize()
            .testTag("page_error_overlay"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.Rounded.CloudOff,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(48.dp),
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.page_error_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center,
            )
            if (info.description.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = info.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(modifier = Modifier.height(20.dp))
            Button(
                onClick = onRetry,
                modifier = Modifier.testTag("page_retry_button"),
            ) {
                Text(text = stringResource(R.string.page_error_retry))
            }
        }
    }
}
