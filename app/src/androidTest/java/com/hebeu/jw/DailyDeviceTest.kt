package com.hebeu.jw

import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import com.hebeu.jw.ui.ArchiveCodec
import com.hebeu.jw.ui.PersonalArchive
import org.junit.Assert.*
import org.junit.Test

class DailyDeviceTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun shareEntryOnlyAcceptsSupportedMimeTypes() {
        fun accepts(mime: String) = Intent(Intent.ACTION_SEND).setPackage(ctx.packageName)
            .setType(mime).resolveActivity(ctx.packageManager)?.className == MainActivity::class.java.name
        assertTrue(accepts("text/plain"))
        assertTrue(accepts("image/png"))
        assertFalse(accepts("application/zip"))
    }

    @Test fun androidKeyDerivationAndFileRoundTrip() {
        val sample = PersonalArchive("sample",false,memory="合成测试")
        val tmp = java.io.File.createTempFile("archive-test-",".hue",ctx.cacheDir)
        try {
            tmp.writeBytes(ArchiveCodec.seal(sample,"sample-password"))
            assertEquals(sample,ArchiveCodec.open(tmp.readBytes(),"sample-password","sample",false))
        } finally { tmp.delete() }
    }
}
