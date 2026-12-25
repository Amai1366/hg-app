package com.hebeu.jw.assistant

import com.hebeu.jw.data.local.SecureStore
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

@Serializable
internal class ModelConfig(val endpoint: String, val model: String, val key: String) {
    val isOfficialDeepSeek: Boolean get() = endpoint.toHttpUrlOrNull()?.host == "api.deepseek.com"
    fun valid(): Boolean {
        val url = endpoint.toHttpUrlOrNull() ?: return false
        return url.isHttps && url.username.isEmpty() && url.password.isEmpty() &&
            url.fragment == null && url.query == null && url.encodedPath.endsWith("/chat/completions") &&
            model.isNotBlank() && model.length <= 128 && key.length in 1..1024 && key.all { it.code in 33..126 }
    }
}

/** Configuration and its last check are written together to the existing encrypted account slot. */
@Serializable
internal class StoredModel(val config: ModelConfig, val check: ModelCheck? = null) {
    companion object {
        fun decode(raw: String): StoredModel? = runCatching {
            Json.decodeFromString<StoredModel>(raw).takeIf { it.config.valid() }
        }.getOrElse {
            // Old versions saved a bare config. Only those records receive the legacy alias migration.
            runCatching {
                val old = Json.decodeFromString<ModelConfig>(raw).takeIf(ModelConfig::valid) ?: return null
                StoredModel(if (old.isOfficialDeepSeek &&
                    old.model in listOf("deepseek-chat", "deepseek-reasoner", "deepseek-v4-flash"))
                    ModelConfig(old.endpoint, "deepseek-flash", old.key) else old)
            }.getOrNull()
        }
    }
}

internal class ModelStore(
    private val get: (String) -> String?, private val put: (String, String) -> Boolean, private val remove: (String) -> Unit,
) {
    constructor(secure: SecureStore) : this(secure::get, secure::put, secure::remove)
    private fun slot(account: String) = "assistant_" + java.security.MessageDigest.getInstance("SHA-256")
        .digest(account.toByteArray()).joinToString("") { "%02x".format(it) }
    private val deskJson = Json { ignoreUnknownKeys = true }
    @Synchronized fun desk(owner: String): StudyDesk {
        val raw = get("desk_" + slot(owner)) ?: return StudyDesk()
        return deskJson.decodeFromString<StudyDesk>(raw)
    }

    @Synchronized fun saveDesk(owner: String, desk: StudyDesk): Boolean =
        put("desk_" + slot(owner), Json.encodeToString(desk))

    /** Archive confirmation also verifies the persisted value through the same read path used on restart. */
    @Synchronized fun commitDeskRestore(owner: String, next: StudyDesk): Boolean {
        val key = "desk_" + slot(owner)
        if (!put(key, Json.encodeToString(next))) return false
        val raw = get(key) ?: return false
        return deskJson.decodeFromString<StudyDesk>(raw) == next
    }

    @Synchronized fun load(account: String): StoredModel? = get(slot(account))?.let { StoredModel.decode(it) }
    @Synchronized fun save(account: String, config: ModelConfig?): Boolean {
        val name = slot(account)
        if (config == null) {
            remove(name)
            return get(name) == null
        }
        return config.valid() && put(name, Json.encodeToString(StoredModel(config)))
    }
    @Synchronized fun recordCheck(account: String, tested: ModelConfig, check: ModelCheck): Boolean {
        val saved = load(account)?.config ?: return false
        if (tested.endpoint != saved.endpoint || tested.model != saved.model || tested.key != saved.key) return false
        return put(slot(account), Json.encodeToString(StoredModel(saved, check)))
    }
}

internal data class ModelRequest(
    val messages: List<JsonObject>,
    val tools: JsonArray? = null,
    val toolChoice: String = "auto",
    val budget: Int = 1200,
)

internal data class ToolCall(val id: String, val name: String, val arguments: String)

internal data class ModelReply(
    val content: String = "",
    val toolCalls: List<ToolCall> = emptyList(),
    val reasoning: String? = null,
) {
    fun assistantMessage(): JsonObject = buildJsonObject {
        put("role", "assistant")
        put("content", if (content.isBlank() && toolCalls.isNotEmpty()) JsonNull else JsonPrimitive(content))
        reasoning?.let { put("reasoning_content", it) }
        if (toolCalls.isNotEmpty()) putJsonArray("tool_calls") {
            toolCalls.forEach { call ->
                addJsonObject {
                    put("id", call.id)
                    put("type", "function")
                    putJsonObject("function") {
                        put("name", call.name)
                        put("arguments", call.arguments)
                    }
                }
            }
        }
    }
}

internal fun message(role: String, content: String): JsonObject = buildJsonObject {
    put("role", role)
    put("content", content)
}

internal fun interface Completion {
    suspend fun run(config: ModelConfig, request: ModelRequest): ModelReply
}

/** Dedicated client: no school cookies, redirects, interceptors or automatic connection retries. */
internal class AssistantGateway(builder: OkHttpClient.Builder = OkHttpClient.Builder()) : Completion {
    private val client = builder
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
        .callTimeout(25, TimeUnit.SECONDS).readTimeout(23, TimeUnit.SECONDS).build()

    override suspend fun run(config: ModelConfig, request: ModelRequest): ModelReply {
        require(config.valid())
        val httpRequest = Request.Builder().url(config.endpoint)
            .header("Authorization", "Bearer ${config.key}")
            .post(payload(config.model, request, config.isOfficialDeepSeek).toRequestBody("application/json".toMediaType()))
            .build()
        return suspendCancellableCoroutine { continuation ->
            val call = client.newCall(httpRequest)
            continuation.invokeOnCancellation { call.cancel() }
            if (!continuation.isActive) return@suspendCancellableCoroutine
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val answer = response.use {
                            if (!it.isSuccessful) throw ModelFailure(when (it.code) {
                                400, 422 -> "模型服务不接受当前请求。"
                                401, 403 -> "模型鉴权失败，请检查密钥。"
                                429 -> "模型限流或额度不足。"
                                else -> "模型请求失败（${it.code}）。"
                            }, toolsUnsupported = request.tools != null && it.code in listOf(400, 422), httpStatus = it.code)
                            val source = requireNotNull(it.body).source()
                            if (source.request(131_073)) throw ModelFailure("模型回复超出大小限制。", invalidReply = true)
                            decode(source.readUtf8())
                        }
                        if (continuation.isActive) continuation.resume(answer)
                    } catch (e: Exception) {
                        if (continuation.isActive) continuation.resumeWithException(e)
                    }
                }
            })
        }
    }

    companion object {
        fun payload(model: String, request: ModelRequest, deepSeek: Boolean = false) = buildJsonObject {
            put("model", model)
            put("max_tokens", request.budget.coerceIn(1, 1200))
            if (deepSeek) putJsonObject("thinking") { put("type", "disabled") }
            put("messages", JsonArray(request.messages))
            request.tools?.let {
                put("tools", it)
                put("tool_choice", request.toolChoice)
            }
        }.toString()

        fun decode(raw: String): ModelReply {
            val choice = Json.parseToJsonElement(raw).jsonObject.getValue("choices").jsonArray.first().jsonObject
            require(choice["finish_reason"]?.jsonPrimitive?.contentOrNull !in listOf("length", "content_filter"))
            val assistant = choice.getValue("message").jsonObject
            val calls = (assistant["tool_calls"] as? JsonArray).orEmpty().map { entry ->
                val obj = entry.jsonObject
                require(obj["type"]?.jsonPrimitive?.content == "function")
                val function = obj.getValue("function").jsonObject
                ToolCall(obj.getValue("id").jsonPrimitive.content,
                    function.getValue("name").jsonPrimitive.content,
                    function.getValue("arguments").jsonPrimitive.content)
            }
            require(calls.size <= 12 && calls.map { it.id }.distinct().size == calls.size &&
                calls.all { it.id.isNotBlank() && it.id.length <= 128 && it.name.length <= 80 && it.arguments.length <= 4000 })
            val content = assistant["content"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            require(content.isNotBlank() || calls.isNotEmpty())
            return ModelReply(content, calls, assistant["reasoning_content"]?.jsonPrimitive?.contentOrNull)
        }
    }
}

internal class ModelFailure(val hint: String, val toolsUnsupported: Boolean = false, val httpStatus: Int? = null,
    val invalidReply: Boolean = false) : IOException()
