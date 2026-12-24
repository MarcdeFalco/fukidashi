package dev.marc.japanesehelper.core.archive

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.zip.CRC32
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/** Archive refusée, avec une raison que l'appli sait expliquer. */
class ArchiveException(val reason: Reason, detail: String? = null) : Exception(detail ?: reason.name) {
    enum class Reason { RAR, SEVEN_ZIP, NOT_ZIP, DAMAGED, ENCRYPTED, UNSUPPORTED, NO_IMAGES }
}

/**
 * Lecteur ZIP sur un [FileChannel], à la place de java.util.zip.ZipFile, qui :
 * - exige un chemin de fichier, donc une copie de toute l'archive reçue d'une autre appli ;
 * - peut refuser les noms qui ne sont pas en UTF-8 (archives japonaises en Shift-JIS).
 *
 * Les lectures sont positionnées : plusieurs pages peuvent être lues en même temps.
 */
class ZipArchive(private val channel: FileChannel) : Closeable {
    class Entry internal constructor(
        val name: String,
        internal val flags: Int,
        internal val method: Int,
        internal val compressedSize: Long,
        internal val size: Long,
        internal val headerOffset: Long,
    ) {
        val isEncrypted get() = flags and FLAG_ENCRYPTED != 0
    }

    val entries: List<Entry> = readDirectory()

    /** Contenu décompressé d'une entrée. */
    fun read(entry: Entry): ByteArray {
        if (entry.isEncrypted) throw ArchiveException(ArchiveException.Reason.ENCRYPTED, entry.name)
        if (entry.size > MAX_ENTRY || entry.compressedSize > MAX_ENTRY) throw damaged("entrée trop grande : ${entry.name}")
        val header = bytes(entry.headerOffset, LOCAL_SIZE)
        if (header.getInt(0) != LOCAL_SIG) throw damaged("en-tête absent : ${entry.name}")
        val start = entry.headerOffset + LOCAL_SIZE + header.u16(26) + header.u16(28)
        val data = bytes(start, entry.compressedSize.toInt()).array()
        return when (entry.method) {
            STORED -> data
            DEFLATED -> inflate(data, entry)
            else -> throw ArchiveException(ArchiveException.Reason.UNSUPPORTED, "compression ${entry.method}")
        }
    }

    override fun close() = channel.close()

    private fun inflate(data: ByteArray, entry: Entry): ByteArray {
        val inflater = Inflater(true)
        try {
            inflater.setInput(data)
            // La taille annoncée n'est qu'une indication : le tampon grandit si elle est fausse
            val out = ByteArrayOutputStream(entry.size.toInt().coerceIn(1024, 16 shl 20))
            val buffer = ByteArray(64 * 1024)
            while (!inflater.finished()) {
                val n = inflater.inflate(buffer)
                if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) throw damaged("données tronquées : ${entry.name}")
                out.write(buffer, 0, n)
                if (out.size() > MAX_ENTRY) throw damaged("entrée trop grande : ${entry.name}")
            }
            return out.toByteArray()
        } catch (e: DataFormatException) {
            throw damaged("${entry.name} : ${e.message}")
        } finally {
            inflater.end()
        }
    }

    private class RawEntry(
        val rawName: ByteArray,
        /** Nom sûr (indicateur UTF-8 ou champ « Unicode Path ») ; sinon l'encodage est à deviner. */
        val knownName: String?,
        val flags: Int,
        val method: Int,
        val compressedSize: Long,
        val size: Long,
        val headerOffset: Long,
    )

    private fun readDirectory(): List<Entry> {
        checkSignature()
        val fileSize = channel.size()
        // Fin du répertoire central : dans les 22 derniers octets, plus un commentaire d'au plus 64 Ko
        val tailSize = minOf(fileSize, END_SIZE + 0xFFFFL).toInt()
        val tailStart = fileSize - tailSize
        val tail = bytes(tailStart, tailSize)
        val end = (tailSize - END_SIZE downTo 0).firstOrNull {
            tail.getInt(it) == END_SIG && it + END_SIZE + tail.u16(it + 20) <= tailSize
        } ?: throw damaged("répertoire central absent")

        var directorySize = tail.u32(end + 12)
        var directoryOffset = tail.u32(end + 16)
        var directoryEnd = tailStart + end

        // Zip64 : plus de 4 Go ou de 65 535 entrées
        if (end >= LOCATOR_SIZE && tail.getInt(end - LOCATOR_SIZE) == LOCATOR_SIG) {
            val at = tail.getLong(end - LOCATOR_SIZE + 8)
            val end64 = bytes(at, END64_SIZE)
            if (end64.getInt(0) != END64_SIG) throw damaged("fin Zip64 absente")
            directorySize = end64.getLong(40)
            directoryOffset = end64.getLong(48)
            directoryEnd = at
        }
        if (directorySize < 0 || directorySize > minOf(directoryEnd, MAX_DIRECTORY)) throw damaged("répertoire central invalide")

        // Données ajoutées avant l'archive : toutes les positions sont décalées d'autant
        val shift = directoryEnd - directorySize - directoryOffset
        val directory = bytes(directoryEnd - directorySize, directorySize.toInt())
        val raw = mutableListOf<RawEntry>()
        var p = 0
        while (p + CENTRAL_SIZE <= directory.limit() && directory.getInt(p) == CENTRAL_SIG) {
            val nameEnd = p + CENTRAL_SIZE + directory.u16(p + 28)
            val extraEnd = nameEnd + directory.u16(p + 30)
            if (extraEnd > directory.limit()) throw damaged("répertoire central tronqué")
            raw += rawEntry(directory, p, nameEnd, extraEnd, shift)
            p = extraEnd + directory.u16(p + 32)
        }
        if (raw.isEmpty() && directorySize > 0) throw damaged("répertoire central illisible")

        val charset = guessCharset(raw.filter { it.knownName == null }.map { it.rawName })
        return raw.map {
            // Certains outils Windows séparent les dossiers par « \ » (après décodage : en Shift-JIS,
            // 0x5C est aussi le second octet de caractères comme 表)
            val name = (it.knownName ?: String(it.rawName, charset)).replace('\\', '/')
            Entry(name, it.flags, it.method, it.compressedSize, it.size, it.headerOffset)
        }
    }

    private fun rawEntry(dir: ByteBuffer, p: Int, nameEnd: Int, extraEnd: Int, shift: Long): RawEntry {
        val flags = dir.u16(p + 8)
        val rawName = dir.array().copyOfRange(p + CENTRAL_SIZE, nameEnd)
        var name = if (flags and FLAG_UTF8 != 0) String(rawName, Charsets.UTF_8) else null
        var compressed = dir.u32(p + 20)
        var size = dir.u32(p + 24)
        var offset = dir.u32(p + 42)

        var x = nameEnd
        while (x + 4 <= extraEnd) {
            val id = dir.u16(x)
            val from = x + 4
            val to = from + dir.u16(x + 2)
            if (to > extraEnd) break
            when (id) {
                EXTRA_ZIP64 -> {
                    // Seuls les champs saturés à 0xFFFFFFFF sont présents, dans cet ordre
                    var q = from
                    fun next(current: Long) =
                        if (current == U32_MAX && q + 8 <= to) dir.getLong(q).also { q += 8 } else current
                    size = next(size)
                    compressed = next(compressed)
                    offset = next(offset)
                }
                EXTRA_UNICODE_PATH -> if (to - from > 5 && dir.u32(from + 1) == CRC32().apply { update(rawName) }.value) {
                    name = String(dir.array(), from + 5, to - from - 5, Charsets.UTF_8)
                }
            }
            x = to
        }
        if (size < 0 || compressed < 0) throw damaged("taille invalide")
        return RawEntry(rawName, name, flags, dir.u16(p + 10), compressed, size, offset + shift)
    }

    private fun checkSignature() {
        if (channel.size() < 4) throw ArchiveException(ArchiveException.Reason.NOT_ZIP)
        val start = bytes(0, 4)
        when (start.getInt(0)) {
            RAR_SIG -> throw ArchiveException(ArchiveException.Reason.RAR)
            SEVEN_ZIP_SIG -> throw ArchiveException(ArchiveException.Reason.SEVEN_ZIP)
        }
    }

    /** [size] octets à la position [at], sans toucher à la position du canal. */
    private fun bytes(at: Long, size: Int): ByteBuffer {
        if (at < 0 || size < 0 || at + size > channel.size()) throw damaged("fichier incomplet")
        val buffer = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        while (buffer.hasRemaining()) {
            if (channel.read(buffer, at + buffer.position()) < 0) throw damaged("fichier incomplet")
        }
        buffer.flip()
        return buffer
    }

    companion object {
        private const val LOCAL_SIG = 0x04034b50
        private const val CENTRAL_SIG = 0x02014b50
        private const val END_SIG = 0x06054b50
        private const val END64_SIG = 0x06064b50
        private const val LOCATOR_SIG = 0x07064b50
        private const val RAR_SIG = 0x21726152
        private const val SEVEN_ZIP_SIG = 0xAFBC7A37.toInt()

        private const val LOCAL_SIZE = 30
        private const val CENTRAL_SIZE = 46
        private const val END_SIZE = 22
        private const val END64_SIZE = 56
        private const val LOCATOR_SIZE = 20

        private const val STORED = 0
        private const val DEFLATED = 8
        private const val FLAG_ENCRYPTED = 1
        private const val FLAG_UTF8 = 1 shl 11
        private const val EXTRA_ZIP64 = 0x0001
        private const val EXTRA_UNICODE_PATH = 0x7075
        private const val U32_MAX = 0xFFFFFFFFL

        private const val MAX_DIRECTORY = 64L shl 20
        /** Une page fait quelques Mo : au-delà, archive piégée ou abîmée. */
        private const val MAX_ENTRY = 128L shl 20

        /** Vrai si le fichier commence comme une archive (ZIP, ou RAR et 7z pour les refuser clairement). */
        fun looksLikeArchive(start: ByteArray): Boolean {
            if (start.size < 4) return false
            val sig = ByteBuffer.wrap(start).order(ByteOrder.LITTLE_ENDIAN).getInt(0)
            return sig in setOf(LOCAL_SIG, END_SIG, RAR_SIG, SEVEN_ZIP_SIG)
        }

        private fun damaged(detail: String) = ArchiveException(ArchiveException.Reason.DAMAGED, detail)

        /** Encodage commun à tous les noms sans indicateur : UTF-8, sinon Shift-JIS (Windows japonais). */
        private fun guessCharset(names: List<ByteArray>): Charset =
            listOf("UTF-8", "windows-31j", "Shift_JIS")
                .mapNotNull { runCatching { Charset.forName(it) }.getOrNull() }
                .firstOrNull { charset -> names.all { it.isValid(charset) } }
                ?: Charsets.ISO_8859_1

        private fun ByteArray.isValid(charset: Charset) = runCatching {
            charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(this))
        }.isSuccess

        private fun ByteBuffer.u16(at: Int) = getShort(at).toInt() and 0xFFFF
        private fun ByteBuffer.u32(at: Int) = getInt(at).toLong() and U32_MAX
    }
}
