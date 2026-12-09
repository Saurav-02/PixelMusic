package com.saurav.pixelmusic.presentation.screens.youtube

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import com.saurav.pixelmusic.presentation.components.PixelToast as Toast
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import com.saurav.pixelmusic.data.remote.youtube.Constants
import kotlinx.coroutines.flow.collectLatest

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun AuthScreen(
    onBack: () -> Unit,
    addAccount: Boolean = false,
    authViewModel: AuthViewModel = hiltViewModel()
) {
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        authViewModel.eventFlow.collectLatest { event ->
            when (event) {
                AuthViewModel.ScreenEvent.Out.LoginCompleted -> {
                    Toast.makeText(context, "Successfully logged in!", Toast.LENGTH_SHORT).show()
                    onBack()
                }
                AuthViewModel.ScreenEvent.Out.LoginDuplicate -> {
                    Toast.makeText(context, "This account is already signed in", Toast.LENGTH_SHORT).show()
                    onBack()
                }
                is AuthViewModel.ScreenEvent.Out.LoginFailed -> {
                    Toast.makeText(context, event.message, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            WebView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )

                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true

                if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
                    WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, true)
                }

                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        view?.evaluateJavascript(
                            "(function(){try{var c=(window.yt&&window.yt.config_)||(window.ytcfg&&window.ytcfg.data_)||{};return JSON.stringify({d:c.DATASYNC_ID||'',v:c.VISITOR_DATA||''});}catch(e){return '';}})()"
                        ) { raw ->
                            val clean = raw?.trim()?.removeSurrounding("\"")?.replace("\\\"", "\"")?.replace("\\\\", "\\")
                            var extractedDataSyncId: String? = null
                            var extractedVisitorData: String? = null
                            if (!clean.isNullOrBlank()) {
                                runCatching {
                                    val obj = org.json.JSONObject(clean)
                                    extractedDataSyncId = obj.optString("d").takeIf { it.isNotBlank() && it != "null" }
                                    extractedVisitorData = obj.optString("v").takeIf { it.isNotBlank() && it != "null" }
                                }
                            }
                            authViewModel.onPageFinished(
                                url = url,
                                extractedDataSyncId = extractedDataSyncId,
                                extractedVisitorData = extractedVisitorData,
                            )
                        } ?: authViewModel.onPageFinished(url)
                    }
                }
                addJavascriptInterface(object {
                    @JavascriptInterface
                    fun onRetrieveDataSyncId(newDataSyncId: String?) {
                        val trimmed = newDataSyncId?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
                        if (trimmed != null) {
                            authViewModel.onDataSyncIdFound(trimmed)
                        }
                    }
                }, "Android")
                if (addAccount) {
                    // Drop the existing Google session so the user gets a fresh
                    // sign-in / account chooser instead of auto-signing in with
                    // the already-added account (which would create a duplicate).
                    CookieManager.getInstance().removeAllCookies {
                        post { loadUrl(Constants.Auth.START_URL) }
                    }
                    CookieManager.getInstance().flush()
                    WebStorage.getInstance().deleteAllData()
                } else {
                    loadUrl(Constants.Auth.START_URL)
                }
            }
        },
        onRelease = { view ->
            view.stopLoading()
            view.destroy()
        }
    )
}
