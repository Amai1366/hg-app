package com.hebeu.jw.parcel

sealed interface ParcelConnectResult {
    data class Connected(val credential: ParcelCredential) : ParcelConnectResult
    data object Cancelled : ParcelConnectResult
    data class Failed(val message: String) : ParcelConnectResult
}

sealed interface ParcelRestoreResult {
    data class Active(val credential: ParcelCredential) : ParcelRestoreResult
    data object Expired : ParcelRestoreResult
    data object Revoked : ParcelRestoreResult
    data class Unavailable(val message: String) : ParcelRestoreResult
}

sealed interface ParcelRenewResult {
    data class Renewed(val credential: ParcelCredential) : ParcelRenewResult
    data object Expired : ParcelRenewResult
    data object Revoked : ParcelRenewResult
    data object Unsupported : ParcelRenewResult
}

sealed interface ParcelDisconnectResult {
    /** 服务商已确认撤销授权及订阅。 */
    data object Revoked : ParcelDisconnectResult

    /** 本机已解除，但远端尚未确认；不能提示已完全撤权。 */
    data class NotConfirmed(val message: String) : ParcelDisconnectResult
}

/**
 * 快递数据源。真实适配器必须依据正式合作文档实现，不猜测外部接口。
 *
 * 取消、过期、撤权和暂时不可用分别用不同结果表达；列表需说明自己是完整快照还是增量事件。
 */
interface ParcelProvider {
    /** 应用配置中的不透明来源标识，不含手机号或账号信息。 */
    val sourceId: String get() = "legacy"
    /** 用于隔离持久化授权，网关地址或客户端变更时必须随之变化。 */
    val sessionNamespace: String get() = sourceId
    val displayName: String
    val isDemo: Boolean get() = false
    val capabilities: ParcelCapabilities
    /** 服务商官方管理 / 解除入口，用于远端撤销未确认时指引用户。 */
    val officialManageUrl: String? get() = null

    suspend fun connect(): ParcelConnectResult
    suspend fun restore(credential: ParcelCredential): ParcelRestoreResult
    suspend fun listParcels(credential: ParcelCredential, cursor: String?): ParcelPage

    /** 列表未带码且服务商支持按件查询时调用，返回可用的取件码或缺失原因。 */
    suspend fun getPickup(credential: ParcelCredential, parcelId: String): PickupCode

    suspend fun renew(credential: ParcelCredential): ParcelRenewResult
    suspend fun disconnect(credential: ParcelCredential): ParcelDisconnectResult
}

/** 数据源可预期的失败类型，仓库据此决定重试、等待或续期。 */
sealed class ParcelException(message: String) : Exception(message) {
    class Network(message: String = "网络连接失败，请检查网络后重试") : ParcelException(message)
    class Service(message: String = "服务暂时不可用，请稍后重试") : ParcelException(message)
    class RateLimited(val retryAfterMs: Long) : ParcelException("请求过于频繁，请稍后重试")
    class Auth(message: String = "授权已失效，请重新连接") : ParcelException(message)
}

/** 恢复已保存会话前先验证设备锁；无法验证时要求重新授权。 */
fun interface ParcelDeviceLock {
    suspend fun verify(): Boolean
}
