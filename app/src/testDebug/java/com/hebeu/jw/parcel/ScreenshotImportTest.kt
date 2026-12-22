package com.hebeu.jw.parcel

import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenshotImportTest {
    @Test fun recognizesSpacedChineseLabelsWithoutGuessingAsciiCodes() {
        assertEquals(
            listOf("001286", "A-02-005"),
            parseScreenshotText("取 件 码：001286\n货 架\nA – 02 – 005", 42).map { it.code },
        )
        assertTrue(parseScreenshotText("取 货\n码 001286\n普通数字 123456", 42).isEmpty())
        assertTrue(parseScreenshotText("登 录 验 证 码：123456\n取 餐 码：234567", 42).isEmpty())
    }

    @Test fun splitFullWidthColonIsOnlyRepairedAfterPickupLabels() {
        assertEquals(listOf("483729"), parseScreenshotText("取 件 码；: 483729", 42).map { it.code })
        assertTrue(parseScreenshotText("验证码;: 728394\n货架编号;: 483729\n984730", 42).isEmpty())
    }

    @Test fun packagedModelsMatchUpstreamDigests() {
        val dir = listOf(File("src/live/assets/ocr/tessdata"), File("app/src/live/assets/ocr/tessdata"))
            .first { it.isDirectory }
        assertEquals(setOf("chi_sim.traineddata", "eng.traineddata"), dir.list().orEmpty().toSet())
        for ((language, expected) in screenshotModelHashes) {
            val digest = MessageDigest.getInstance("SHA-256").digest(File(dir, "$language.traineddata").readBytes())
            assertEquals(language, expected, digest.joinToString("") { "%02x".format(it) })
        }
    }
}
