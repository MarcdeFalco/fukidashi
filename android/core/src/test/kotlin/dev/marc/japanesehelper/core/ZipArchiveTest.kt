package dev.marc.japanesehelper.core

import dev.marc.japanesehelper.core.archive.ArchiveException
import dev.marc.japanesehelper.core.archive.NaturalOrder
import dev.marc.japanesehelper.core.archive.PageNames
import dev.marc.japanesehelper.core.archive.ZipArchive
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.channels.FileChannel
import java.nio.charset.Charset
import java.nio.file.StandardOpenOption
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ZipArchiveTest {
    private fun zip(names: List<String>, charset: Charset = Charsets.UTF_8, stored: Boolean = false): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out, charset).use { zip ->
            for (name in names) {
                val data = content(name)
                zip.putNextEntry(ZipEntry(name).apply {
                    if (stored) {
                        method = ZipEntry.STORED
                        size = data.size.toLong()
                        crc = CRC32().apply { update(data) }.value
                    }
                })
                zip.write(data)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    /** Contenu propre à chaque nom, moitié compressible, moitié aléatoire. */
    private fun content(name: String) = name.toByteArray() + ByteArray(100_000) + Random(name.hashCode()).nextBytes(100_000)

    private fun <T> open(bytes: ByteArray, block: (ZipArchive) -> T): T {
        val file = File.createTempFile("archive", ".cbz")
        try {
            file.writeBytes(bytes)
            return FileChannel.open(file.toPath(), StandardOpenOption.READ).use { block(ZipArchive(it)) }
        } finally {
            file.delete()
        }
    }

    private fun failure(bytes: ByteArray, block: (ZipArchive) -> Unit = {}) =
        assertFailsWith<ArchiveException> { open(bytes, block) }.reason

    @Test
    fun readsStoredAndDeflatedEntries() {
        for (stored in listOf(false, true)) open(zip(listOf("1.jpg", "2.jpg"), stored = stored)) { zip ->
            assertEquals(listOf("1.jpg", "2.jpg"), zip.entries.map { it.name })
            zip.entries.forEach { assertContentEquals(content(it.name), zip.read(it)) }
        }
    }

    @Test
    fun readsShiftJisNames() {
        // 表 et ソ contiennent l'octet 0x5C (« \ ») en Shift-JIS : ce n'est pas un séparateur
        val names = listOf("第１０話/表紙.jpg", "第２話/ソ.jpg")
        open(zip(names, Charset.forName("windows-31j"))) { zip ->
            assertEquals(names, zip.entries.map { it.name })
            assertEquals(names.reversed(), PageNames.pagesOf(zip).map { it.name })
            assertContentEquals(content(names[0]), zip.read(zip.entries[0]))
        }
    }

    @Test
    fun readsUtf8NamesAndBackslashes() {
        open(zip(listOf("第1巻\\表紙.jpg"))) { assertEquals("第1巻/表紙.jpg", it.entries.single().name) }
        // Indicateur UTF-8 absent (macOS, vieux outils) : noms devinés
        val bytes = zip(listOf("巻.jpg"), Charsets.UTF_8)
        for (i in 0 until bytes.size - 10) {
            val sig = bytes.copyOfRange(i, i + 4).toList()
            if (sig == listOf<Byte>(0x50, 0x4b, 1, 2)) bytes[i + 9] = 0
        }
        open(bytes) { assertEquals("巻.jpg", it.entries.single().name) }
    }

    @Test
    fun readsArchiveWithPrefixAndComment() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use {
            it.setComment("commentaire")
            it.putNextEntry(ZipEntry("1.jpg"))
            it.write(content("1.jpg"))
        }
        open(ByteArray(1234) { 1 } + out.toByteArray()) { assertContentEquals(content("1.jpg"), it.read(it.entries.single())) }
    }

    @Test
    fun readsZip64Directory() {
        // Plus de 65 535 entrées : Java écrit alors un répertoire Zip64
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            repeat(70_000) {
                zip.putNextEntry(ZipEntry("$it.jpg"))
                zip.write(it and 0xFF)
            }
        }
        open(out.toByteArray()) { zip ->
            assertEquals(70_000, zip.entries.size)
            assertContentEquals(byteArrayOf((69_999 and 0xFF).toByte()), zip.read(zip.entries.last()))
        }
    }

    @Test
    fun explainsRefusals() {
        val good = zip(listOf("1.jpg"))
        assertEquals(ArchiveException.Reason.RAR, failure("Rar!....".toByteArray()))
        assertEquals(ArchiveException.Reason.SEVEN_ZIP, failure(byteArrayOf(0x37, 0x7A, 0xBC.toByte(), 0xAF.toByte(), 0x27, 0x1C)))
        assertEquals(ArchiveException.Reason.NOT_ZIP, failure(ByteArray(0)))
        assertEquals(ArchiveException.Reason.DAMAGED, failure(good.copyOf(good.size / 2)))
        val encrypted = good.copyOf()
        val central = (0 until good.size - 4).last { good[it] == 0x50.toByte() && good[it + 1] == 0x4b.toByte() && good[it + 2] == 1.toByte() && good[it + 3] == 2.toByte() }
        encrypted[central + 8] = (encrypted[central + 8].toInt() or 1).toByte()
        assertEquals(ArchiveException.Reason.ENCRYPTED, failure(encrypted) { it.read(it.entries[0]) })
    }

    @Test
    fun corruptedArchivesOnlyRaiseArchiveException() {
        val good = zip(listOf("a/1.jpg", "a/2.jpg"), Charset.forName("windows-31j"))
        val random = Random(1)
        repeat(300) {
            val bad = good.copyOf()
            // Abîmer surtout la fin : répertoire central
            repeat(5) { bad[bad.size - 1 - random.nextInt(200)] = random.nextInt().toByte() }
            try {
                open(bad) { zip -> zip.entries.forEach { zip.read(it) } }
            } catch (_: ArchiveException) {
            }
        }
    }

    @Test
    fun keepsOnlyPages() {
        assertTrue(PageNames.isPage("a/001.JPG"))
        for (name in listOf("__MACOSX/a/._001.jpg", "a/__MACOSX/1.jpg", "a/._001.jpg", ".thumbs/1.jpg", "ComicInfo.xml", ".DS_Store", "a.jpg/", "Thumbs.db")) {
            assertTrue(!PageNames.isPage(name), name)
        }
    }

    @Test
    fun sortsPagesInReadingOrder() {
        val expected = listOf(
            "cover.jpg",
            "ch1/page.jpg", "ch1/page1.jpg", "ch1/page1.5.jpg", "ch1/page02.jpg", "ch1/page10.png",
            "ch1/bonus/1.jpg",
            "Ch2/１.jpg", "Ch2/２.jpg", "Ch2/１０.jpg",
            "ch10/1.jpg",
            "Vol.11/1.jpg", "Vol.12/1.jpg",
        )
        repeat(20) { assertEquals(expected, expected.shuffled(Random(it)).sortedWith(NaturalOrder)) }
    }
}
