package com.hebeu.jw.ui

import com.hebeu.jw.assistant.StudyNote
import com.hebeu.jw.data.HomeLayout
import com.hebeu.jw.schedule.ScheduleEdit
import com.hebeu.jw.todo.TodoItem
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
internal data class PersonalArchive(
    val owner: String, val demo: Boolean,
    val tasks: List<TodoItem>? = null, val edits: List<ScheduleEdit>? = null,
    val layout: HomeLayout? = null, val names: Map<String,String>? = null,
    val x: Float = 0f, val y: Float = 1f,
    val notes: List<StudyNote>? = null, val memory: String? = null,
    val tone: String = "温柔", val pace: String = "正常"
) {
    fun verify(user: String, isDemo: Boolean) {
        require(owner == user && user.isNotBlank() && demo == isDemo)
        val todos = tasks.orEmpty()
        require(todos.size <= 10000 && todos.distinctBy { it.id }.size == todos.size)
        require(todos.all { it.id.isNotBlank() && it.title.isNotBlank() && (it.dueAt == null || it.dueAt in 0L..253402300799999L) })
        val changes = edits.orEmpty()
        require(changes.size <= 10000 && changes.distinctBy { it.id }.size == changes.size)
        require(changes.all { it.op in setOf(ScheduleEdit.ADD, ScheduleEdit.CANCEL, ScheduleEdit.MOVE) &&
            it.date in -100000L..100000L && it.originalDate in -100000L..100000L &&
            (it.op == ScheduleEdit.CANCEL || it.startPeriod in 1..50 && it.endPeriod in it.startPeriod..50) })
        require(notes.orEmpty().size <= 8 && notes.orEmpty().all { it.text.length <= 20000 })
        require(memory.orEmpty().length <= 5000 && x.isFinite() && y.isFinite())
    }
}

internal object ArchiveCodec {
    const val LIMIT = 8 * 1024 * 1024
    private val magic = "HUEB01".toByteArray()
    private val random = SecureRandom()

    private fun cipher(password: String, header: ByteArray, mode: Int): Cipher {
        require(password.length in 10..128)
        val spec = PBEKeySpec(password.toCharArray(),header.copyOfRange(6,22),600000,256)
        val key = try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
            finally { spec.clearPassword() }
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(key,"AES"), GCMParameterSpec(128,header,22,12))
                updateAAD(header)
            }
        } finally { key.fill(0) }
    }

    fun seal(data: PersonalArchive, password: String): ByteArray {
        data.verify(data.owner,data.demo)
        val raw = Json.encodeToString(data).toByteArray()
        require(raw.size <= LIMIT - 50)
        val header = magic + ByteArray(28).also(random::nextBytes)
        return header + cipher(password,header,Cipher.ENCRYPT_MODE).doFinal(raw)
    }

    fun open(bytes: ByteArray, password: String, owner: String, demo: Boolean): PersonalArchive {
        require(bytes.size in 51..LIMIT && bytes.copyOf(6).contentEquals(magic))
        val plain = cipher(password,bytes.copyOf(34),Cipher.DECRYPT_MODE).doFinal(bytes,34,bytes.size-34)
        return Json.decodeFromString<PersonalArchive>(plain.decodeToString()).also { it.verify(owner,demo) }
    }
}
