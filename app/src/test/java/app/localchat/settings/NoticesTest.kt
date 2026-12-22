package app.localchat.settings

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NoticesTest {
    private val licenses = File("src/main/assets/licenses")

    @Test
    fun everyLicenseTextIsBundled() = Notices.all.flatMap { it.licenses }.distinct().forEach {
        assertTrue("$it.txt missing", licenses.resolve("$it.txt").isFile)
    }

    @Test
    fun bundledGplIsTheRepositoryLicense() = assertEquals(File("../LICENSE").readText(), licenses.resolve("GPL-3.0.txt").readText())

    @Test
    fun everyProjectIsInTheNoticesFile() {
        val notices = File("../THIRD_PARTY_NOTICES.md").readText()
        Notices.all.drop(1).forEach { assertTrue("${it.name} not in THIRD_PARTY_NOTICES.md", it.source in notices) }
    }

    @Test
    fun readsAnEntryByItsLocalHeader() {
        val name = "chrome/toolkit/content/global/license.html"
        val page = "<html><body>x</body></html>".toByteArray()
        fun stored(entry: String, bytes: ByteArray) = ZipEntry(entry).apply {
            method = ZipEntry.STORED; size = bytes.size.toLong(); crc = CRC32().apply { update(bytes) }.value
        }
        val zip = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { z ->
                // The name also appears inside another file: only a real entry header counts.
                z.putNextEntry(stored("other.txt", name.toByteArray())); z.write(name.toByteArray())
                z.putNextEntry(stored(name, page)); z.write(page)
            }
        }.toByteArray()
        assertArrayEquals(page, Notices.entry(zip, name))
    }

    @Test
    fun splitsThePageAtEachLicenseWithoutLinks() {
        val pages = Notices.pages("<html><body id=\"x\"><h1>Licenses</h1><h2><a id=\"mpl\"></a>MPL</h2><pre>a\nb</pre><h2>MIT</h2><a href=\"https://x\">x</a></body>")
        assertEquals(listOf("<h1>Licenses</h1>", "<h2>MPL</h2><p>a<br>b</p>", "<h2>MIT</h2>x</body>"), pages)
    }
}
