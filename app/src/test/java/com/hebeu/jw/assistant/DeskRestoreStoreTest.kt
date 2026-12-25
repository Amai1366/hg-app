package com.hebeu.jw.assistant

import org.junit.Assert.*
import org.junit.Test

class DeskRestoreStoreTest {
    @Test fun acknowledgeOnlyCommittedDataThatCanBeReopened() {
        var content: String? = null
        fun store() = ModelStore({ content }, { _,v -> content = v; true }, { content = null })
        val target = StudyDesk(memory="合成学习偏好")
        assertTrue(store().commitDeskRestore("demo:sample",target))
        assertEquals(target,store().desk("demo:sample"))
        val denied = ModelStore({ content }, { _,_ -> false }, { })
        assertFalse(denied.commitDeskRestore("demo:sample",target))
        val notWritten = ModelStore({ null }, { _,_ -> true }, { })
        assertFalse(notWritten.commitDeskRestore("demo:sample",StudyDesk()))
    }
}
