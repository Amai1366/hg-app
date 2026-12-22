package com.hebeu.jw.data.local

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/** 仅保存已通过对应资源校验的快照。旧目录只参与清理。 */
class CacheStore internal constructor(root: File, private val now: () -> Long = System::currentTimeMillis) {
    constructor(context: Context) : this(context.filesDir)

    internal data class Entry(val raw: String, val ts: Long, val source: String)
    private val dir = File(root, "jw_verified_v1")
    private val legacy = File(root, "jw_cache")
    private val memory = LinkedHashMap<String, Entry>(16, 0.75f, true)
    private var generation = 0L

    @Synchronized
    internal fun generation() = generation

    @Synchronized
    internal fun read(key: String, expectedGeneration: Long): Entry? {
        if (expectedGeneration != generation) return null
        memory[key]?.let { return it }
        return runCatching {
            val obj = Json.parseToJsonElement(fileFor(key).readText()) as JsonObject
            if ((obj["key"] as? JsonPrimitive)?.content != key) return null
            val raw = (obj["data"] as? JsonPrimitive)?.content ?: return null
            val time = (obj["verifiedAt"] as? JsonPrimitive)?.longOrNull?.takeIf { it > 0 } ?: return null
            val source = (obj["source"] as? JsonPrimitive)?.content ?: return null
            Entry(raw, time, source).also { remember(key, it) }
        }.getOrNull()
    }

    @Synchronized
    internal fun write(key: String, raw: String, source: String, expectedGeneration: Long): Pair<Entry, Boolean>? {
        if (expectedGeneration != generation) return null
        val entry = Entry(raw, now(), source)
        remember(key, entry)
        val persisted = runCatching {
            dir.mkdirs()
            val obj = buildJsonObject {
                put("key", key)
                put("verifiedAt", entry.ts)
                put("source", source)
                put("data", raw)
            }
            val target = fileFor(key)
            val temporary = Files.createTempFile(dir.toPath(), "snapshot-", ".tmp")
            try {
                java.io.FileOutputStream(temporary.toFile()).use {
                    it.write(obj.toString().toByteArray(Charsets.UTF_8))
                    it.fd.sync()
                }
                Files.move(temporary, target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } finally {
                Files.deleteIfExists(temporary)
            }
        }.isSuccess
        return entry to persisted
    }

    /** Remove the pre-allowlist profile only for the specified account; never touch personal content or other cached resources. */
    @Synchronized
    internal fun dropLegacyProfile(owner: String) {
        val key = "${owner.length}:$owner:profile"
        val entry = read(key, generation) ?: return
        val obj = runCatching { Json.parseToJsonElement(entry.raw) as? JsonObject }.getOrNull()
        if ((obj?.get("profileVersion") as? JsonPrimitive)?.content == "2") return
        if (fileFor(key).delete() || !fileFor(key).exists()) memory.remove(key)
    }

    @Synchronized
    fun count(): Int = files().size

    @Synchronized
    fun sizeBytes(): Long = files().sumOf(File::length)

    @Synchronized
    fun clear(): Int {
        generation++
        memory.clear()
        return files().count { it.delete() }
    }

    private fun remember(key: String, entry: Entry) {
        memory[key] = entry
        if (memory.size > 64) memory.remove(memory.keys.first())
    }

    private fun files() = listOf(dir, legacy).flatMap { it.listFiles()?.filter(File::isFile).orEmpty() }

    private fun fileFor(key: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        return File(dir, hash.joinToString("") { "%02x".format(it) } + ".json")
    }
}
