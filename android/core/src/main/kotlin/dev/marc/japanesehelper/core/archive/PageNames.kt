package dev.marc.japanesehelper.core.archive

import java.text.Normalizer

/** Pages d'une archive : images seulement, dans l'ordre de lecture. */
object PageNames {
    private val IMAGE_EXT = setOf("jpg", "jpeg", "jfif", "png", "webp", "gif", "bmp", "avif", "heic", "heif")

    fun isPage(name: String): Boolean {
        val parts = name.split('/')
        // Fichiers ajoutés par macOS (__MACOSX/, ._001.jpg) et dossiers cachés
        if (parts.any { it == "__MACOSX" || (it.startsWith(".") && it != "." && it != "..") }) return false
        return parts.last().substringAfterLast('.', "").lowercase() in IMAGE_EXT
    }

    /** Pages de l'archive [zip], triées. */
    fun pagesOf(zip: ZipArchive): List<ZipArchive.Entry> =
        zip.entries.filter { isPage(it.name) }
            .map { it to NaturalOrder.key(it.name) }
            .sortedWith(compareBy(NaturalOrder.keys) { it.second })
            .map { it.first }
}

/**
 * Tri « naturel » des chemins : page2 avant page10, dossier par dossier. Dans un dossier, les
 * fichiers (la couverture, souvent) passent avant les sous-dossiers.
 */
object NaturalOrder : Comparator<String> {
    private val chunks = Regex("[0-9]+|[^0-9]+")

    /** Chemin découpé une fois pour toutes : dossiers, puis morceaux de texte et nombres. */
    class Key internal constructor(internal val parts: List<List<String>>)

    fun key(path: String): Key {
        val parts = path.split('/').filter { it.isNotEmpty() }
        return Key(
            parts.mapIndexed { i, part ->
                // Sans l'extension du fichier : page.jpg avant page1.jpg, 1.jpg avant 1.5.jpg
                val name = if (i == parts.lastIndex) part.substringBeforeLast('.') else part
                // NFKC : chiffres pleine chasse (１０ = 10), et が en un seul caractère (macOS en écrit deux)
                chunks.findAll(Normalizer.normalize(name, Normalizer.Form.NFKC).lowercase()).map { it.value }.toList()
            },
        )
    }

    val keys = Comparator<Key> { a, b ->
        for (i in 0 until minOf(a.parts.size, b.parts.size)) {
            val aIsFile = i == a.parts.lastIndex
            val bIsFile = i == b.parts.lastIndex
            if (aIsFile != bIsFile) return@Comparator if (aIsFile) -1 else 1
            val cmp = compareParts(a.parts[i], b.parts[i])
            if (cmp != 0) return@Comparator cmp
        }
        a.parts.size.compareTo(b.parts.size)
    }

    override fun compare(a: String, b: String): Int = keys.compare(key(a), key(b))

    private fun compareParts(a: List<String>, b: List<String>): Int {
        for (i in 0 until minOf(a.size, b.size)) {
            val cmp = if (a[i][0] in '0'..'9' && b[i][0] in '0'..'9') compareNumbers(a[i], b[i]) else a[i].compareTo(b[i])
            if (cmp != 0) return cmp
        }
        return a.size.compareTo(b.size)
    }

    private fun compareNumbers(a: String, b: String): Int {
        val x = a.trimStart('0')
        val y = b.trimStart('0')
        return if (x.length != y.length) x.length.compareTo(y.length) else x.compareTo(y)
    }
}
