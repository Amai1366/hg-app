package com.hebeu.jw.assistant

import java.io.IOException
import java.io.InterruptedIOException
import javax.net.ssl.SSLException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable

/** No user question, account, tool definitions or campus data are ever put into this request. */
@Serializable
internal enum class ModelCheckResult(val label: String, val advice: String) {
    READY("连接通过", "所选模型已对测试消息作答。"),
    AUTH("鉴权失败", "检查 API 密钥是否有效，以及是否有权调用此模型。"),
    NOT_FOUND("模型或地址不存在", "核对模型 ID 与完整的聊天接口地址。"),
    QUOTA("额度不足或请求过多", "检查服务商额度与频率限制，稍后再试。"),
    TIMEOUT("连接超时", "未在时限内收到回复。请检查网络后重试。"),
    TLS("安全连接失败", "请检查 HTTPS 地址及服务端证书。"),
    NETWORK("无法连接", "请检查网络、服务域名后重试。"),
    REJECTED("请求被拒绝", "服务不接受当前配置。请核对服务商的模型 ID 和接口格式。"),
    INVALID_REPLY("未通过回复验证", "服务已有响应，但没有返回预期的聊天回执。"),
    SERVICE("服务暂不可用", "模型服务暂未完成请求，可稍后重试。"),
}

@Serializable
internal data class ModelCheck(val result: ModelCheckResult, val checkedAt: Long)

internal suspend fun Completion.checkModel(config: ModelConfig): ModelCheckResult = try {
    val reply = run(config, ModelRequest(messages = listOf(message("user", "Reply with only OK.")), budget = 96))
    if (reply.toolCalls.isEmpty() && reply.content.trim().trimEnd('.', '。', '!').equals("OK", ignoreCase = true))
        ModelCheckResult.READY else ModelCheckResult.INVALID_REPLY
} catch (e: CancellationException) {
    throw e
} catch (e: ModelFailure) {
    if (e.invalidReply) ModelCheckResult.INVALID_REPLY else when (e.httpStatus) {
        401, 403 -> ModelCheckResult.AUTH
        402, 429 -> ModelCheckResult.QUOTA
        404 -> ModelCheckResult.NOT_FOUND
        408, 504 -> ModelCheckResult.TIMEOUT
        400, 405, 422 -> ModelCheckResult.REJECTED
        else -> ModelCheckResult.SERVICE
    }
} catch (_: InterruptedIOException) {
    ModelCheckResult.TIMEOUT
} catch (_: SSLException) {
    ModelCheckResult.TLS
} catch (_: IOException) {
    ModelCheckResult.NETWORK
} catch (_: Exception) {
    ModelCheckResult.INVALID_REPLY
}
