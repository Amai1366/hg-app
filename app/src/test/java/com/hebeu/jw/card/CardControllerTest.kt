package com.hebeu.jw.card

import com.hebeu.jw.data.model.SCHOOL_ZONE
import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class CardControllerTest {
    private class Preferences : CardStorage {
        var masked = false
        var reads = 0
        var writes = 0
        override suspend fun hidden(): Boolean { reads++; return masked }
        override suspend fun setHidden(value: Boolean): Boolean { writes++; masked = value; return true }
        override suspend fun clear() = Unit
    }

    @Test fun realUserNeverOpensDemoOrTouchesCardStorage() = runBlocking {
        val prefs = Preferences()
        val card = CardController(this, prefs)
        card.attach("local-test", demo = false)
        card.refresh()
        card.toggleHidden()
        yield()
        assertFalse(card.state.value.connected)
        assertNull(card.state.value.balance)
        assertNull(card.state.value.entries)
        assertEquals(0, prefs.reads + prefs.writes)
    }

    @Test fun offlineSampleIsLabelledAndHasBoundedHistory() = runBlocking {
        val card = CardController(this, Preferences())
        val day = LocalDate.now(SCHOOL_ZONE)
        card.attach("demo", demo = true)
        yield()
        assertTrue(card.state.value.demo)
        assertEquals(BigDecimal("86.50"), card.state.value.balance)
        assertEquals(3, card.state.value.entries!!.size)
        assertTrue(card.state.value.entries!!.all { it.kind == "演示消费" })
        card.history(day.minusDays(3))
        assertTrue(card.state.value.entries!!.isEmpty())
        card.history(day.plusDays(1))
        assertEquals(day.minusDays(3), card.state.value.day)
    }

    @Test fun demoHasIndependentPersistentVisibilityButSwitchClearsFigures() = runBlocking {
        val prefs = Preferences()
        val first = CardController(this, prefs)
        first.attach("demo", demo = true)
        yield()
        first.toggleHidden()
        yield()
        assertTrue(first.state.value.hidden)
        first.attach("local-test", demo = false)
        assertNull(first.state.value.balance)
        assertFalse(first.state.value.demo)
        val reopened = CardController(this, prefs)
        reopened.attach("demo", demo = true)
        yield()
        assertTrue(reopened.state.value.hidden)
        reopened.attach(null, demo = true)
        assertFalse(reopened.state.value.connected)
    }

    private class GatedVisibility(var persisted: Boolean = false) : CardStorage {
        var readGate: CompletableDeferred<Unit>? = null
        var commitGate: CompletableDeferred<Boolean>? = null
        var attempts = 0
        var failRead = false
        var failWrite = false
        override suspend fun hidden(): Boolean {
            readGate?.await()
            check(!failRead)
            return persisted
        }
        override suspend fun setHidden(value: Boolean): Boolean {
            attempts++
            val succeeded = commitGate?.await() ?: true
            check(!failWrite)
            if (succeeded) persisted = value
            return succeeded
        }
        override suspend fun clear() = Unit
    }

    @Test fun onlyCommittedStateIsAnnouncedAndRapidTapsDoNotRace() = runBlocking {
        val prefs = GatedVisibility()
        val card = CardController(this, prefs)
        card.attach("demo", true)
        assertFalse(card.state.value.hidden)
        prefs.commitGate = CompletableDeferred()
        card.toggleHidden()
        card.toggleHidden()
        assertEquals(1, prefs.attempts)
        assertTrue(card.state.value.visibilityPending)
        assertFalse(card.state.value.hidden)
        assertNotEquals("显示金额", card.state.value.visibilityActionLabel)
        assertFalse(prefs.persisted)
        prefs.commitGate!!.complete(true)
        yield()
        assertEquals("显示金额", card.state.value.visibilityActionLabel)
        assertTrue(prefs.persisted)
        val restarted = CardController(this, prefs)
        restarted.attach("demo", true)
        assertTrue(restarted.state.value.hidden)
        assertFalse(restarted.state.value.visibilityPending)
        restarted.toggleHidden()
        assertEquals(2, prefs.attempts)
        assertFalse(prefs.persisted)
        assertEquals("隐藏金额", restarted.state.value.visibilityActionLabel)
    }

    @Test fun failedCommitDoesNotRevealMaskedAmountOrPoisonNextLaunch() = runBlocking {
        val prefs = GatedVisibility(persisted = true)
        val card = CardController(this, prefs)
        card.attach("demo", true)
        prefs.commitGate = CompletableDeferred()
        card.toggleHidden()
        assertTrue(card.state.value.hidden)
        prefs.commitGate!!.complete(false)
        yield()
        assertFalse(card.state.value.visibilityPending)
        assertTrue(card.state.value.hidden)
        assertNotNull(card.state.value.notice)
        prefs.commitGate = null
        prefs.failWrite = true
        card.toggleHidden()
        assertTrue(card.state.value.hidden)
        assertFalse(card.state.value.visibilityPending)
        assertTrue(prefs.persisted)
        val restarted = CardController(this, prefs)
        restarted.attach("demo", true)
        assertTrue(restarted.state.value.hidden)
    }

    @Test fun loadingNeverAdvertisesConfirmedHiddenStateAndErrorsFailMasked() = runBlocking {
        val prefs = GatedVisibility()
        prefs.readGate = CompletableDeferred()
        val card = CardController(this, prefs)
        card.attach("demo", true)
        assertTrue(card.state.value.hidden) // Mask before reading; do not expose a false success label.
        assertTrue(card.state.value.visibilityPending)
        assertNotEquals("显示金额", card.state.value.visibilityActionLabel)
        card.toggleHidden()
        assertEquals(0, prefs.attempts)
        prefs.readGate!!.complete(Unit)
        yield()
        assertFalse(card.state.value.hidden)
        assertEquals("隐藏金额", card.state.value.visibilityActionLabel)
        prefs.failRead = true
        val restart = CardController(this, prefs)
        restart.attach("demo", true)
        assertTrue(restart.state.value.hidden)
        assertNotNull(restart.state.value.notice)
    }
}
