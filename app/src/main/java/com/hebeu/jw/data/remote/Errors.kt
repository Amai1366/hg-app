package com.hebeu.jw.data.remote

import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** 把各种异常翻译成用户能看懂、能据此行动的中文提示。 */
fun describeThrowable(t: Throwable): String = when (t) {
    is HttpFailure -> t.message ?: "网络请求失败"
    is SessionExpiredException -> t.message ?: "登录已过期，请重新登录"
    is UnknownHostException -> "无法解析服务器地址（请检查网络连接）"
    is SocketTimeoutException -> "连接教务服务器超时（校外访问可能需要先连学校 VPN）"
    is ConnectException -> "无法连接教务服务器（网络不可用或被拒绝）"
    is SSLException -> "无法建立 HTTPS 安全连接"
    is IOException -> "无法连接教务平台，请检查网络后重试"
    else -> "暂时无法处理教务平台响应，请稍后再试"
}
