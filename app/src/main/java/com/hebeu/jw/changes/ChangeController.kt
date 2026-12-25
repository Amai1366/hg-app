package com.hebeu.jw.changes

import android.content.Context
import android.content.SharedPreferences
import java.util.Base64
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class ChangeStore(private val prefs: SharedPreferences) {
    fun read(key: String) = prefs.getString(key,null)?.let(JournalCodec::decode) ?: AcademicJournal()
    fun write(key: String, journal: AcademicJournal, generation: Long) = synchronized(lock) {
        if (generation==storeEpoch.get()) check(prefs.edit().putString(key,JournalCodec.encode(journal)).commit())
    }
    fun clear() = synchronized(lock) { check(prefs.edit().clear().commit()) }
    companion object {
        private val lock=Any()
        val storeEpoch=AtomicLong()
        const val FILE="hue_academic_changes_v1"
        fun purge(context:Context) = synchronized(lock) {
            storeEpoch.incrementAndGet()
            ChangeStore(context.getSharedPreferences(FILE,Context.MODE_PRIVATE)).clear()
        }
        // Reversible exact encoding, not a short hash: two different owners cannot alias the same partition.
        fun bucket(owner: String,demo: Boolean) =
            (if(demo) "demo:" else "user:") + Base64.getUrlEncoder().withoutPadding().encodeToString(owner.toByteArray(Charsets.UTF_8))
    }
}
/** Main-thread facade, serialized background persistence. Never expose rows belonging to an old binding. */
internal class ChangeController(context: Context, scope: CoroutineScope, private val stillLoggedIn: (String,Boolean)->Boolean) {
    private val store = ChangeStore(context.getSharedPreferences(ChangeStore.FILE,Context.MODE_PRIVATE))
    private val queue = Channel<suspend ()->Unit>(Channel.UNLIMITED)
    private val counter = AtomicLong()
    private val tickets = java.util.concurrent.ConcurrentHashMap<String,Long>()
    @Volatile private var owner: String? = null
    @Volatile private var demo = false
    @Volatile private var epoch = 0L
    private val state = MutableStateFlow(ChangeFeed())
    val feed = state.asStateFlow()
    private val detail = MutableStateFlow<String?>(null)
    val selected = detail.asStateFlow()
    data class Ticket(val owner: String,val demo: Boolean,val epoch: Long,val domain: String,val seq: Long,val storeEpoch: Long)

    init { scope.launch(Dispatchers.IO) { for(work in queue) work() } }
    private fun fresh(t: Ticket,checkSequence: Boolean = true): Boolean =
        ChangeStore.storeEpoch.get()==t.storeEpoch && owner==t.owner && epoch==t.epoch && demo==t.demo && stillLoggedIn(t.owner,t.demo) &&
            (!checkSequence || tickets[t.domain]==t.seq)
    private fun actionTicket(): Ticket? = owner?.let { Ticket(it,demo,epoch,"",0L,ChangeStore.storeEpoch.get()) }
    fun start(domain: String): Ticket? {
        val t=actionTicket() ?: return null
        val seq=counter.incrementAndGet()
        tickets[domain]=seq
        return t.copy(domain=domain,seq=seq)
    }
    fun bind(next: String?, isDemo: Boolean) {
        epoch++; owner=next; demo=isDemo; tickets.clear(); state.value=ChangeFeed(demo=isDemo); detail.value=null
        val t=actionTicket() ?: return
        submit(t, false) { _, _ -> null }
    }
    suspend fun clearAll() {
        val done=kotlinx.coroutines.CompletableDeferred<Unit>()
        ChangeStore.storeEpoch.incrementAndGet(); epoch++; tickets.clear(); state.value=ChangeFeed(demo=demo); detail.value=null
        // Queue barrier: a write already in progress finishes before deletion; subsequent reads start after deletion.
        val generation=epoch
        queue.trySend {
            try { store.clear() }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { withContext(Dispatchers.Main.immediate) { if (epoch==generation) state.value=state.value.copy(warning="变更记录清理失败，请重试") } }
            finally { done.complete(Unit) }
        }
        done.await()
    }
    fun observe(t: Ticket?, at: Long, snapshot: ()->ChangeSnapshot?) {
        t ?: return
        submit(t, true) { old, _ -> snapshot()?.let { ChangeDiff.apply(old,it,at) } }
    }
    fun open(id: String) { if(state.value.events.any { it.id==id }) detail.value=id }
    fun close() { detail.value=null }
    fun markRead(id: String) {
        val t=actionTicket() ?: return
        submit(t,false) { old,_ -> old.markRead(id) }
    }
    private fun submit(t: Ticket, checkSequence: Boolean, transform: (AcademicJournal,Long)->AcademicJournal?) {
        queue.trySend {
            if(fresh(t,checkSequence)) {
                try {
                    val key=ChangeStore.bucket(t.owner,t.demo)
                    val old=store.read(key); val now=System.currentTimeMillis()
                    val next=transform(old,now) ?: old
                    if(fresh(t,checkSequence)) {
                        if(next!=old) store.write(key,next,t.storeEpoch)
                        val nextFeed=next.feed(now,t.demo)
                        withContext(Dispatchers.Main.immediate) { if(fresh(t,false)) state.value=nextFeed }
                    }
                } catch(c: CancellationException) { throw c }
                catch(_: Exception) { withContext(Dispatchers.Main.immediate) {
                    if(fresh(t,false)) state.value=state.value.copy(warning="暂时无法读写本机变更记录")
                } }
            }
        }
    }
}
