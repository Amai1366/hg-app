package com.hebeu.jw.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hebeu.jw.data.repo.AuthState
import com.hebeu.jw.ui.components.Banner
import com.hebeu.jw.ui.components.BannerKind
import com.hebeu.jw.ui.components.CampusGlass
import com.hebeu.jw.ui.kit.CampusButton
import com.hebeu.jw.ui.kit.CampusButtonStyle
import androidx.compose.material3.Checkbox
import com.hebeu.jw.ui.kit.CampusTextField
import androidx.compose.material3.Text
import com.hebeu.jw.ui.kit.CampusIcon
import com.hebeu.jw.ui.kit.CampusListCard
import com.hebeu.jw.ui.kit.CampusDefaults
import com.hebeu.jw.ui.kit.CampusTheme

@Composable
fun LoginScreen(vm: MainViewModel, state: AuthState.LoggedOut, onOpenParcels: (() -> Unit)? = null,
    onOpenOffline: (() -> Unit)? = null, onOpenIdentity: (() -> Unit)? = null, accessMessage: String? = null) {
    val login by vm.login.collectAsStateWithLifecycle()
    val phase by vm.loginPhase.collectAsStateWithLifecycle()
    var showMessage by remember(state) { mutableStateOf(true) }
    var showDetails by remember { mutableStateOf(false) }
    var confirmNewOwner by remember { mutableStateOf(false) }
    val image = remember(state.captchaImage) {
        state.captchaImage?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
    }
    VisibleRefresh(interval = 60_000) { recovered -> if (recovered && state.canConfirm) vm.confirmLogin() }
    var username by rememberSaveable { mutableStateOf(vm.savedUsername) }
    var password by remember { mutableStateOf("") }
    var captcha by remember { mutableStateOf("") }
    var remember by rememberSaveable { mutableStateOf(vm.rememberDefault) }

    LaunchedEffect(state) {
        captcha = ""
        if (state.canConfirm) password = ""
    }

    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val demo = com.hebeu.jw.BuildConfig.BUILD_TYPE == "demo"
    val cs = CampusTheme.colorScheme
    fun submit() {
        if (state.canConfirm || login.loading || (state.captchaRequired && (image == null || captcha.isBlank()))) return
        if (username.isNotBlank() && password.isNotEmpty()) {
            showMessage = true
            if (vm.savedUsername.isNotBlank() && vm.savedUsername != username.trim()) confirmNewOwner = true
            else vm.login(username, password, captcha, remember)
        }
    }

    if (confirmNewOwner) androidx.compose.material3.AlertDialog(
        onDismissRequest = { confirmNewOwner = false },
        title = { Text("切换到另一账号？") },
        text = { Text("新账号核对成功后，本机会清除原账号的校园卡会话、已收录的快递码和桌面课表，并停用自动收取。原账号的作业和调课仍然保留。") },
        confirmButton = { androidx.compose.material3.TextButton(onClick = {
            confirmNewOwner = false; showMessage = true; vm.login(username, password, captcha, remember)
        }) { Text("继续登录") } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { confirmNewOwner = false }) { Text("取消") } },
    )
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CampusDefaults.groupedBackground())
            .systemBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (!keyboardVisible) {
            Spacer(Modifier.height(24.dp))
            CampusGlass {
                Column(Modifier.fillMaxWidth().padding(24.dp)) {
                    CampusIcon("graduation-cap", tint = cs.primary, size = 40.dp, contentDescription = null)
                    Spacer(Modifier.height(16.dp))
                    Text("HUE助手", style = CampusTheme.textStyles.largeTitle.copy(fontWeight = FontWeight.Bold), color = cs.onBackground)
                    Spacer(Modifier.height(4.dp))
                    Text("河北工程大学校园服务 · 学生独立开发", style = CampusTheme.textStyles.subhead, color = cs.onSurface)
                }
            }
            Spacer(Modifier.height(16.dp))
        } else {
            Spacer(Modifier.height(8.dp))
        }

        CampusListCard {
            Column(Modifier.padding(18.dp)) {
                if (demo) {
                    Text("演示版使用本地示例数据，无需输入账号。", color = cs.onSurface)
                } else if (!state.canConfirm) {
                    CampusTextField(
                        value = username,
                        onValueChange = { if (!login.loading) username = it; showMessage = false },
                        placeholder = "学号 / 用户名",
                        leading = { CampusIcon("user-round", size = 20.dp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next),
                    )
                    Spacer(Modifier.height(12.dp))
                    CampusTextField(
                        value = password,
                        onValueChange = { if (!login.loading) password = it; showMessage = false },
                        placeholder = "密码",
                        leading = { CampusIcon("lock-keyhole", size = 20.dp) },
                        secure = true,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = if (state.captchaRequired) ImeAction.Next else ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = { submit() }),
                    )

                    if (state.captchaRequired) {
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CampusTextField(
                                value = captcha,
                                onValueChange = { captcha = it.filter { c -> c.isLetterOrDigit() }.take(6); showMessage = false },
                                placeholder = "验证码",
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(onDone = { submit() }),
                            )
                            Spacer(Modifier.width(10.dp))
                            Box(
                                modifier = Modifier
                                    .width(116.dp).height(48.dp)
                                    .clip(CampusTheme.shapes.small)
                                    .background(CampusDefaults.fill())
                                    .clickable { vm.refreshCaptcha() },
                                contentAlignment = Alignment.Center,
                            ) {
                                val bmp = image
                                if (bmp != null) {
                                    Image(bitmap = bmp, contentDescription = "验证码，点击刷新", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(2.dp))
                                } else {
                                    Text("点击刷新", style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .clip(CampusTheme.shapes.medium)
                            .clickable(enabled = !login.loading) { remember = !remember }
                            .padding(vertical = 6.dp),
                    ) {
                        Checkbox(checked = remember, onCheckedChange = { if (!login.loading) remember = it })
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("记住密码", style = CampusTheme.textStyles.body, color = cs.onSurface)
                            Text("加密保存在本机，用于登录过期后自动续期", style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                        }
                    }
                }

                if (showMessage) state.message?.let { message ->
                    Spacer(Modifier.height(10.dp))
                    Banner(message, if (state.canConfirm) BannerKind.WARNING else BannerKind.INFO)
                }

                if (!login.loading && state.message != null) {
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .widthIn(min = 48.dp)
                            .clip(CampusTheme.shapes.full)
                            .clickable { showDetails = !showDetails }
                            .padding(horizontal = 4.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            if (showDetails) "收起核对记录" else "查看核对记录",
                            color = cs.primary,
                            style = CampusTheme.textStyles.footnote,
                        )
                    }
                    if (showDetails) vm.authDiagnostics().takeLast(2).forEach { event ->
                        Text(event.name + " · " + event.detail, style = CampusTheme.textStyles.footnote)
                    }
                }

                Spacer(Modifier.height(16.dp))
                CampusButton(
                    onClick = {
                        if (demo) vm.enterDemo()
                        else if (state.canConfirm) vm.confirmLogin() else submit()
                    },
                    enabled = !login.loading && (demo || state.canConfirm || (username.isNotBlank() && password.isNotEmpty() &&
                        (!state.captchaRequired || (image != null && captcha.isNotBlank())))),
                    style = CampusButtonStyle.Prominent,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    val label = when {
                        login.loading -> phase ?: "正在处理…"
                        demo -> "进入演示"
                        state.canConfirm -> "重新确认"
                        else -> "登录"
                    }
                    Text(label, style = CampusTheme.textStyles.body)
                }
                if (login.loading || state.canConfirm) {
                    Spacer(Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .widthIn(min = 48.dp)
                            .clip(CampusTheme.shapes.full)
                            .clickable {
                                if (login.loading) vm.cancelLogin() else {
                                    password = ""
                                    captcha = ""
                                    username = ""
                                    vm.switchAccount()
                                }
                            }
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(if (login.loading) "取消" else "切换账号", color = cs.primary)
                    }
                }
            }
        }

        if (onOpenOffline != null) {
            Spacer(Modifier.height(12.dp))
            CampusButton(onClick = onOpenOffline, modifier = Modifier.fillMaxWidth()) { Text("验证设备锁 · 离线查看") }
            Text("只读查看上次核对的账号资料，不会登录教务。", style = CampusTheme.textStyles.footnote)
        }
        accessMessage?.let { Banner(it, BannerKind.WARNING) }
        if (onOpenIdentity != null) {
            Spacer(Modifier.height(8.dp))
            CampusButton(onClick = onOpenIdentity, modifier = Modifier.fillMaxWidth()) { Text("无需教务账号 · 打开取件平台") }
        }
        if (onOpenParcels != null) {
            Spacer(Modifier.height(12.dp))
            CampusListCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenParcels)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CampusIcon("package", tint = cs.primary, size = 22.dp, contentDescription = null)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("我的快递", style = CampusTheme.textStyles.subhead.copy(fontWeight = FontWeight.Bold), color = cs.onSurface)
                        Text("查看取件码与驿站包裹 · 无需登录教务", style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                    }
                    CampusIcon("chevron-right", size = 16.dp, tint = cs.onSurfaceVariant, contentDescription = null)
                }
            }
        }

        Spacer(Modifier.height(20.dp))
        Text(
            if (demo) "演示数据不代表实际教务安排。" else "非官方客户端，直接连接学校教务平台。\n登录信息与缓存仅保存在本机。",
            style = CampusTheme.textStyles.footnote.copy(textAlign = TextAlign.Center),
            color = cs.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
    }
}
