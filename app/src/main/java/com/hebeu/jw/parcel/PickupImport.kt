package com.hebeu.jw.parcel

import java.text.Normalizer
import java.util.UUID
import kotlinx.serialization.Serializable

/** 自动导入先按发件应用过滤，再访问通知内容。短信、聊天和支付应用不在此列。 */
internal val parcelSources = mapOf(
    "com.cainiao.wireless" to "菜鸟",
    "com.taobao.taobao" to "淘宝",
    "com.tmall.wireless" to "天猫",
    "com.xunmeng.pinduoduo" to "拼多多",
    "com.jingdong.app.mall" to "京东",
    "com.ss.android.ugc.aweme" to "抖音",
    "com.xingin.xhs" to "小红书",
    "com.sf.activity" to "顺丰速运",
    "com.Kingdee.Express" to "快递100",
)

internal object PickupImport {
    private val unsafe = Regex("验证码|校验码|动态码|身份码|登录|支付|退款|取餐|外卖|寄件码|已取走|已取件|已出库|已退回|本人已签收|已失效")
    private val context = Regex("快递|包裹|驿站|自提柜|丰巢|取件|取货|提货|代收点|取包码")
    private const val PARTS = "[A-Za-z0-9]{1,6}(?:-[A-Za-z0-9]{1,6}){1,3}"
    private val marked = Regex(
        "(?:取件码|取货码|提货码|取包码|取件编号|提取码|凭(?:码)?)" +
            "[为是\\s:【\\[（(「“]*($PARTS|[a-zA-Z0-9]{3,10})(?![a-zA-Z0-9-])"
    )
    private val token = Regex("(?:$PARTS|[A-Za-z0-9]{3,10})")
    private val shelf = Regex("(?<![A-Za-z0-9-])[A-Za-z0-9]{1,4}(?:-[A-Za-z0-9]{1,5}){2,3}(?![A-Za-z0-9-])")
    private val spacedDash = Regex(" *- *")
    private val date = Regex("(?:19|20)[0-9]{2}-[01]?[0-9]-[0-3]?[0-9]")
    private val station = Regex(
        "(?:放在|放至|存放于|已到达|已到|已存入|请到|请至|前往|取件点[: ]*|^|[，,。\\s】])" +
            "([\u4e00-\u9fffA-Za-z0-9·（）()\\-]{0,24}?(?:菜鸟驿站|驿站|自提柜|快递柜|代收点|服务站|快递站|自提点|丰巢)(?:[（(][^()（）\\n]{1,16}[）)])?)"
    )
    private val locationPrefix = Regex(".*(?:已送达|已到达|放在|放至|派送至|送至|存放于|已到|已存入|请到|请至|前往)")
    private val carrier = Regex("顺丰|中通|圆通|申通|韵达|极兔|邮政|京东物流|德邦|EMS")
    private val tail = Regex("(?:运单|单号|快递|包裹)尾号[: ]*([0-9]{4})(?![0-9])")
    private val dash = Regex("[‐‑–—−－]")

    fun normalize(raw: String): String =
        Normalizer.normalize(raw.take(8192), Normalizer.Form.NFKC).replace(dash, "-").trim()

    fun valid(code: String) = token.matches(code) && code.any { it in '0'..'9' } && code.length <= 20 && !date.matches(code)

    /** 截图或主动粘贴允许独立的货架码，仍需用户核对，不推测纯数字单号。 */
    fun parse(raw: String, source: String, at: Long, automatic: Boolean): List<LocalPickup> {
        val text = normalize(raw)
        if (automatic && (!context.containsMatchIn(text) || unsafe.containsMatchIn(text))) return emptyList()
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val found = mutableListOf<LocalPickup>()
        for ((i, line) in lines.withIndex()) {
            if (found.size >= 50) break
            if (unsafe.containsMatchIn(line)) continue
            val previous = lines.getOrNull(i - 1).orEmpty()
            val label = previous.takeIf { it.endsWith("码") || it.endsWith("码:") }.orEmpty()
            if (unsafe.containsMatchIn(label)) continue
            val content = "$label $line".replace(spacedDash, "-")
            val codes = marked.findAll(content).map { it.groupValues[1] }.toMutableList()
            val plain = content.trim()
            if (codes.isEmpty() && !automatic && valid(plain) && '-' in plain && label.isBlank()) codes.add(plain)
            if (codes.isEmpty() && (!automatic || "取件" in text || "待取" in text)) {
                shelf.findAll(plain).forEach { codes.add(it.value) }
            }
            val detail = if (automatic) text else listOf(line, previous, lines.getOrNull(i + 1).orEmpty()).joinToString("\n")
            for (code in codes.filter(::valid)) {
                if (found.size >= 50) break
                found.add(
                    LocalPickup(
                        source = source, at = at, code = code,
                        station = station.find(detail)?.groupValues?.get(1)?.replace(locationPrefix, "")
                            ?.takeUnless { Regex("[0-9]{7,}").containsMatchIn(it) }.orEmpty(),
                        carrier = carrier.find(detail)?.value.orEmpty(),
                        tail = tail.find(detail)?.groupValues?.get(1).orEmpty(),
                    )
                )
            }
        }
        return found.distinctBy { Triple(it.code, it.station, it.tail) }
    }
}

internal const val RETENTION = 7L * 24 * 60 * 60 * 1000

@Serializable
internal data class LocalPickup(
    val source: String,
    val at: Long,
    val code: String,
    val station: String = "",
    val carrier: String = "",
    val tail: String = "",
    val id: String = UUID.randomUUID().toString(),
) {
    fun asParcel() = Parcel(
        id = id, source = source, carrierCode = carrier,
        carrier = listOf(carrier, source).filter { it.isNotBlank() }.joinToString(" · "),
        waybillTail = tail, status = ParcelStatus.PENDING, stationName = station.ifBlank { null },
        arrivedAt = at, updatedAt = at, code = PickupCode(PickupCodeState.AVAILABLE, code, at + RETENTION),
    )
}

@Serializable
internal data class PickupList(
    val entries: List<LocalPickup> = emptyList(),
    // 已处理的通知事件标识。移除包裹后重新扫描通知栏也不会恢复旧码。
    val seen: Map<String, Long> = emptyMap(),
    val clearedAt: Long = 0,
) {
    fun recent(now: Long) = copy(
        entries = entries.filter { it.at > now - RETENTION },
        seen = seen.filterValues { it > now - RETENTION },
    )

    fun add(incoming: List<LocalPickup>, now: Long, event: String? = null): PickupList {
        val current = recent(now)
        if (incoming.isEmpty() || event in current.seen) return current
        val list = current.entries.toMutableList()
        for (item in incoming) {
            if (item.at <= now - RETENTION || item.at > now || !PickupImport.valid(item.code)) continue
            if (event != null && item.at <= clearedAt) continue
            if (list.none {
                    it.code == item.code && it.station == item.station && it.tail == item.tail &&
                        it.source == item.source && it.carrier == item.carrier
                }) list.add(item)
        }
        return current.copy(
            entries = list.sortedByDescending { it.at }.take(200),
            seen = if (event == null) current.seen else (current.seen + (event to now)).entries
                .toList().takeLast(500).associate { it.toPair() },
        )
    }
}
