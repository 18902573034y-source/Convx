/**
 * Convx Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.convx.music.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.convx.music.LocalPlayerAwareWindowInsets
import com.convx.music.constants.SavedAccount
import com.convx.music.constants.VisitorDataKey
import com.convx.music.ui.component.FrostedTopBar
import com.convx.music.ui.ios.compat.AppTheme
import com.convx.music.ui.ios.compat.Text
import com.convx.music.ui.utils.backToMain
import com.convx.music.utils.rememberPreference
import com.convx.music.viewmodels.AccountSettingsViewModel
import com.convx.netease.NeteaseCrypto
import com.convx.netease.NeteaseSession
import com.convx.netease.QrLoginStatus
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.delay
import org.koin.androidx.compose.koinViewModel

/**
 * Holds the cookie/visitorData/channel-list from a completed login while
 * [ChannelPickerScreen] is on screen. Kept for source compatibility; the
 * NetEase QR flow has a single account and never populates it.
 */
object PendingChannelLogin {
    var cookie: String = ""
    var visitorData: String = ""
    var channels: List<SavedAccount> = emptyList()
}

/**
 * NetEase Cloud Music QR sign-in: shows a QR code to scan with the NetEase
 * app, polls until confirmed, then persists the session through the existing
 * account slots (cookie + stable device id) and restarts.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(
    navController: NavController,
) {
    val context = LocalContext.current
    val accountSettingsViewModel: AccountSettingsViewModel = koinViewModel()
    var storedDeviceId by rememberPreference(VisitorDataKey, "")
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var statusText by remember { mutableStateOf("正在生成二维码…") }
    var refreshTick by remember { mutableStateOf(0) }

    LaunchedEffect(refreshTick) {
        val client = NeteaseSession.client
        if (client.deviceId.isNullOrBlank()) {
            client.deviceId = storedDeviceId.takeIf { it.isNotBlank() }
                ?: NeteaseCrypto.randomHex(16)
            storedDeviceId = client.deviceId.orEmpty()
        }
        val key = runCatching { NeteaseSession.api.qrLoginKey() }.getOrNull()
        if (key == null) {
            statusText = "二维码生成失败，检查网络后点按重试"
            return@LaunchedEffect
        }
        qrBitmap = runCatching {
            encodeQrBitmap(NeteaseSession.api.qrLoginUrl(key), sizePx = 720)
        }.getOrNull()
        statusText = "打开网易云音乐，扫码登录"
        while (true) {
            delay(2000)
            val status = runCatching { NeteaseSession.api.qrLoginCheck(key) }
                .getOrDefault(QrLoginStatus.UNKNOWN)
            when (status) {
                QrLoginStatus.WAITING_SCAN -> statusText = "打开网易云音乐，扫码登录"
                QrLoginStatus.WAITING_CONFIRM -> statusText = "已扫码，请在手机上确认登录"
                QrLoginStatus.EXPIRED -> {
                    statusText = "二维码已过期，正在刷新…"
                    refreshTick++
                    return@LaunchedEffect
                }
                QrLoginStatus.SUCCESS -> {
                    val cookie = client.cookie.orEmpty()
                    val account = runCatching { NeteaseSession.api.account() }.getOrNull()
                    statusText = "登录成功"
                    accountSettingsViewModel.applyChannelAndRestart(
                        context = context,
                        cookie = cookie,
                        visitorData = client.deviceId.orEmpty(),
                        chosenDataSyncId = account?.userId?.toString().orEmpty(),
                        allChannels = listOfNotNull(
                            account?.let {
                                SavedAccount(
                                    it.userId.toString(),
                                    it.nickname,
                                    null,
                                    it.avatarUrl,
                                )
                            },
                        ),
                    )
                    return@LaunchedEffect
                }
                QrLoginStatus.UNKNOWN -> Unit
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().background(AppTheme.colorScheme.background),
    ) {
        FrostedTopBar(
            title = "网易云登录",
            titleAlpha = 1f,
            onBack = navController::navigateUp,
            onBackLongClick = navController::backToMain,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .windowInsetsPadding(
                    LocalPlayerAwareWindowInsets.current.only(
                        WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal,
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(32.dp),
            ) {
                val bitmap = qrBitmap
                if (bitmap != null) {
                    Box(
                        modifier = Modifier
                            .size(264.dp)
                            .background(Color.White),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = "网易云登录二维码",
                            modifier = Modifier.size(240.dp),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(24.dp))
                Text(text = statusText)
            }
        }
    }
}

private fun encodeQrBitmap(content: String, sizePx: Int): Bitmap {
    val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx)
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    for (x in 0 until sizePx) {
        for (y in 0 until sizePx) {
            bitmap.setPixel(
                x,
                y,
                if (matrix.get(x, y)) android.graphics.Color.BLACK
                else android.graphics.Color.WHITE,
            )
        }
    }
    return bitmap
}
