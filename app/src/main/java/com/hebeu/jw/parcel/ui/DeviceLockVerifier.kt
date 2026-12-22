package com.hebeu.jw.parcel.ui

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import com.hebeu.jw.parcel.ParcelDeviceLock
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * 用系统自带的「确认设备锁」界面验证本人（PIN / 图案 / 密码 / 生物识别由系统决定）。
 * 设备没有锁屏或用户取消，都视为未验证；不展示受保护数据，不删除原授权。
 */
class DeviceLockVerifier(private val activity: ComponentActivity) : ParcelDeviceLock {
    private var pending: CancellableContinuation<Boolean>? = null

    private val launcher: ActivityResultLauncher<Intent> =
        activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val continuation = pending
            pending = null
            if (continuation != null && continuation.isActive) {
                continuation.resume(result.resultCode == Activity.RESULT_OK)
            }
        }

    // 系统确认凭据界面同时支持 PIN / 图案 / 密码 / 生物识别，无需再引入生物识别依赖。
    @Suppress("DEPRECATION")
    override suspend fun verify(): Boolean {
        val keyguard = activity.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager ?: return false
        if (!keyguard.isDeviceSecure) return false
        val intent = keyguard.createConfirmDeviceCredentialIntent("验证设备锁", "验证后查看我的快递") ?: return false
        return suspendCancellableCoroutine { continuation ->
            pending = continuation
            continuation.invokeOnCancellation { if (pending === continuation) pending = null }
            try {
                launcher.launch(intent)
            } catch (e: Exception) {
                pending = null
                if (continuation.isActive) continuation.resume(false)
            }
        }
    }
}
