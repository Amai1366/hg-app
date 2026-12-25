package com.hebeu.jw

import com.hebeu.jw.data.local.CacheStore
import com.hebeu.jw.data.model.LoadResult
import com.hebeu.jw.data.parse.parseAcademicProgress
import com.hebeu.jw.data.remote.JwClient
import com.hebeu.jw.data.remote.ProgressPageEncoding
import com.hebeu.jw.data.remote.ResponseFormatException
import com.hebeu.jw.data.repo.JwRepository
import kotlinx.coroutines.runBlocking
import okio.Buffer
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.charset.Charset

class AcademicProgressEncodingTest {
    @get:Rule val temporary = TemporaryFolder()
    private val gb = Charset.forName("GB18030")
    // Synthetic N105515 HTML; no campus account, real course results or cookies.
    private val page = """
        <html><head><meta http-equiv="Content-Type" content="text/html; charset=gbk"></head><body>
        <div>平均学分绩点：<a name="showGpa">查看</a> 3.25</div>
        <p class="title1" yqzdxf="8" yxxf="2"><span>合成分类</span><span>要求学分：8</span></p>
        <div class="more_con"><table><tr>
        <td>1</td><td>2026</td><td>1</td><td>T001</td><td></td>
        <td>&amp;lt;span&amp;gt;&amp;#27979;试课程&amp;lt;/span&amp;gt;</td>
        <td></td><td>选修</td><td>2</td><td></td><td></td><td>3.0</td><td>合格</td>
        </tr></table></div></body></html>
    """.trimIndent()

    @Test fun realEntryDecodesLegacyBytesBeforeCachingAndPreservesGoodSnapshotOnMalformedResponse() = runBlocking {
        LocalSchool().use { school ->
            val auth = school.auth()
            auth.restore()
            auth.login("20260001", "synthetic", null, false)
            val repo = JwRepository(CacheStore(temporary.newFolder()), auth)
            val seen = java.util.concurrent.atomic.AtomicReference<String>()
            school.query = {
                seen.set(it.path)
                it.response.setHeader("Content-Type", "text/html").setBody(Buffer().write(page.toByteArray(gb)))
            }
            val ok = repo.getAcademicProgress(true) as LoadResult.Ok
            assertEquals(JwClient.PROGRESS_PATH.substringBefore('?'), seen.get())
            assertEquals(3.25, ok.data.gpa!!, 0.0)
            assertEquals("合成分类", ok.data.categories.single().title)
            assertEquals("测试课程", ok.data.categories.single().courses.single().title)
            school.query = { it.response.setBody(Buffer().write(byteArrayOf(0xff.toByte(), 0))) }
            val stale = repo.getAcademicProgress(true) as LoadResult.Ok
            assertEquals(ok.data, stale.data)
            assertEquals(ok.updatedAt, stale.updatedAt)
            assertNotNull(stale.warning)
        }
    }

    @Test fun serverMessageAndUnrelatedRedirectCannotBecomeOfficialGpa() = runBlocking {
        LocalSchool().use { school ->
            val auth = school.auth()
            auth.restore()
            auth.login("20260001", "synthetic", null, false)
            val repo = JwRepository(CacheStore(temporary.newFolder()), auth)
            school.query = { it.reply(200, """{"message":"平均绩点：4.99"}""", "application/json") }
            val json = repo.getAcademicProgress(true) as LoadResult.Err
            assertTrue(json.message.contains("未返回学业情况网页"))
            school.query = {
                if (it.path == "/notice") it.reply(200, "<p>平均绩点：4.99</p>")
                else it.response.setResponseCode(302).setHeader("Location", "/notice")
            }
            val redirect = repo.getAcademicProgress(true) as LoadResult.Err
            assertTrue(redirect.message.contains("其他页面"))
        }
    }

    @Test fun wrongProxyHeaderOrStaleDocumentDeclarationCannotOverrideKnownChineseText() {
        assertEquals(page, ProgressPageEncoding.decode(page.toByteArray(gb), "text/html; charset=UTF-8"))
        assertEquals(page, ProgressPageEncoding.decode(page.toByteArray(), "text/html; charset=gb2312"))
        val gbOnly = "<html><meta charset='GB18030'><div>稀有汉字𠀀</div></html>"
        assertEquals(gbOnly, ProgressPageEncoding.decode(gbOnly.toByteArray(gb), "text/html"))
        val noDeclaration = "<main>平均绩点：2.1</main>"
        assertEquals(noDeclaration, ProgressPageEncoding.decode(noDeclaration.toByteArray(gb), "text/html"))
    }

    @Test fun unicodeBomBeatsConflictingDeclarations() {
        val utf8 = byteArrayOf(0xef.toByte(), 0xbb.toByte(), 0xbf.toByte()) + page.toByteArray()
        val utf16 = byteArrayOf(0xff.toByte(), 0xfe.toByte()) + page.toByteArray(Charsets.UTF_16LE)
        assertEquals(page, ProgressPageEncoding.decode(utf8, "text/html; charset=gbk"))
        assertEquals(page, ProgressPageEncoding.decode(utf16, "text/html; charset=gbk"))
    }

    @Test fun brokenEncodingAndBinaryReturnAnActionableLocalErrorNotCopiedHtml() {
        for (bytes in listOf(byteArrayOf(0xef.toByte(), 0xbb.toByte(), 0xbf.toByte(), 0xff.toByte()),
            byteArrayOf(0, 1, 2), "<p>学业情况\uFFFD</p>".toByteArray())) {
            val error = assertThrows(ResponseFormatException::class.java) { ProgressPageEncoding.decode(bytes, "text/html") }
            assertTrue(error.message.orEmpty().contains("文字编码"))
            assertFalse(error.message.orEmpty().contains("<p>"))
        }
    }

    @Test fun categoryMarkupDoesNotHideNameAndCreditsNeverBecomeAGpa() {
        val noGpa = parseAcademicProgress(page.replace("""<div>平均学分绩点：<a name="showGpa">查看</a> 3.25</div>""", ""))
        assertNull(parseAcademicProgress("""<a name="showGpa">查询</a>尚未发布，已修 3 门""").gpa)
        assertNull(noGpa.gpa)
        assertEquals("合成分类", noGpa.categories.single().title)
    }
}