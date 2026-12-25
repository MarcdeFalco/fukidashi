package dev.marc.japanesehelper

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import dev.marc.japanesehelper.core.text.Analysis
import dev.marc.japanesehelper.core.text.DictEntry
import dev.marc.japanesehelper.core.text.Kana
import dev.marc.japanesehelper.core.text.Lang
import dev.marc.japanesehelper.core.text.Sense
import dev.marc.japanesehelper.core.text.WordDictionary
import dev.marc.japanesehelper.core.text.WordFrequency
import dev.marc.japanesehelper.core.text.WordKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File

data class KanjiInfo(
    val literal: String,
    val onyomi: List<String>,
    val kunyomi: List<String>,
    val meaningsFr: List<String>,
    val meaningsEn: List<String>,
    val grade: Int?,
    val strokes: Int?,
    val jlpt: Int?,
)

/** JMdict + KANJIDIC (export/build_dictionary.py), en lecture seule. */
class Dictionary private constructor(private val db: SQLiteDatabase) : WordDictionary {
    private val tags: Map<String, String> by lazy {
        db.rawQuery("SELECT name, description FROM tag", null).use { c ->
            buildMap { while (c.moveToNext()) put(c.getString(0), c.getString(1)) }
        }
    }

    /**
     * Entrées dont une forme est exactement [text], les plus courantes d'abord. Entre homophones écrits en
     * kana : ceux qui s'écrivent d'habitude ainsi, puis selon la fréquence du mot (買う avant 飼う, 普通 avant 不通).
     */
    override fun lookup(text: String, limit: Int): List<DictEntry> =
        db.rawQuery(
            """SELECT e.id, e.kanji, e.kana, e.senses_en, e.senses_fr, e.common, $FREQUENCY AS freq, MIN(f.rank) AS r
               FROM form f JOIN entry e ON e.id = f.entry_id
               WHERE f.text = ? GROUP BY e.id ORDER BY r, ${if (Kana.hasKanji(text)) "" else "$HOMOPHONES, "}e.id LIMIT ?""",
            arrayOf(text, limit.toString()),
        ).use { c ->
            val found = buildList { while (c.moveToNext()) add(entry(c) to c.getInt(7)) }
            if (Kana.hasKanji(text)) return found.map { it.first }
            val usuallyKana = { e: DictEntry -> e.kanji.isEmpty() || e.senses.any { "uk" in it.misc } }
            found.sortedWith(compareBy({ it.second }, { (e, _) -> if (usuallyKana(e)) 0 else e.frequency ?: Int.MAX_VALUE })).map { it.first }
        }

    /** Entrée JMdict [id], ou null si elle a disparu du dictionnaire. */
    fun entry(id: Long): DictEntry? =
        db.rawQuery("SELECT id, kanji, kana, senses_en, senses_fr, common, $FREQUENCY FROM entry e WHERE id = ?", arrayOf(id.toString()))
            .use { c -> if (c.moveToFirst()) entry(c) else null }

    private fun entry(c: android.database.Cursor) = DictEntry(
        id = c.getLong(0),
        kanji = forms(c.getString(1)),
        kana = forms(c.getString(2)),
        commonKana = forms(c.getString(2), commonOnly = true),
        senses = senses(c.getString(3)),
        sensesFr = c.getString(4)?.let(::senses).orEmpty(),
        common = c.getInt(5) == 1,
        frequency = WordFrequency.of(c.getLong(0), c.intOrNull(6)),
    )

    /**
     * Lectures de Kuromoji (IPADIC) vérifiées par JMdict (indice du mot -> lecture corrigée) :
     * Kuromoji se trompe parfois (夜中 lu やちゅう, 一人 lu いちにん). Mots de 2 kanji ou plus : on
     * impose la lecture courante de l'entrée la plus courante. Un seul kanji (方 : ほう/かた,
     * 何 : なに/なん) : on garde le choix de Kuromoji, qui dépend du contexte, sauf lecture
     * inconnue de JMdict.
     */
    fun readings(analysis: Analysis): Map<Int, String> = buildMap {
        analysis.words.forEachIndexed { i, w ->
            val kanji = w.surface.count(Kana::isKanji)
            if (kanji == 0 || w.kind in setOf(WordKind.VERB, WordKind.I_ADJECTIVE, WordKind.COPULA)) return@forEachIndexed
            val entries = lookup(w.surface)
            val top = entries.firstOrNull() ?: return@forEachIndexed
            val usual = (top.commonKana.ifEmpty { top.kana }).map(Kana::toHiragana)
            val allKnown = entries.flatMap { it.kana }.map(Kana::toHiragana)
            val wrong = when {
                w.reading == null -> true
                kanji >= 2 && top.common -> w.reading !in usual
                else -> w.reading !in allKnown
            }
            if (wrong) usual.firstOrNull()?.let { put(i, it) }
        }
    }

    fun kanji(literal: String): KanjiInfo? =
        db.rawQuery(
            "SELECT onyomi, kunyomi, meanings_fr, meanings_en, grade, strokes, jlpt FROM kanji WHERE literal = ?",
            arrayOf(literal),
        ).use { c ->
            if (!c.moveToFirst()) return null
            KanjiInfo(
                literal, strings(c.getString(0)), strings(c.getString(1)), strings(c.getString(2)), strings(c.getString(3)),
                c.intOrNull(4), c.intOrNull(5), c.intOrNull(6),
            )
        }

    /** Libellé court d'un code JMdict (nature, registre…) dans la langue [lang]. */
    fun tagLabel(code: String, lang: Lang): String {
        val fr = lang == Lang.FR
        (if (fr) TAG_FR else TAG_EN)[code]?.let { return it }
        return when {
            code.startsWith("v5") -> if (fr) "verbe godan" else "godan verb" // v5k, v5r, v5s…
            code.startsWith("v1") -> if (fr) "verbe ichidan" else "ichidan verb"
            code.startsWith("v2") || code.startsWith("v4") -> if (fr) "verbe ancien (classique)" else "archaic verb (classical)"
            code.startsWith("vs") -> if (fr) "verbe en する" else "する verb"
            else -> tags[code] ?: code // description anglaise de JMdict
        }
    }

    private fun android.database.Cursor.intOrNull(i: Int) = if (isNull(i)) null else getInt(i)

    private fun forms(json: String, commonOnly: Boolean = false): List<String> = JSONArray(json).let { a ->
        (0 until a.length()).map { a.getJSONArray(it) }.filter { !commonOnly || it.getInt(1) == 1 }.map { it.getString(0) }
    }

    private fun strings(json: String?): List<String> = json?.let { JSONArray(it) }?.let { a -> List(a.length()) { a.getString(it) } }.orEmpty()

    private fun senses(json: String): List<Sense> = JSONArray(json).let { a ->
        List(a.length()) { i ->
            val s = a.getJSONObject(i)
            Sense(strings(s.optJSONArray("g")?.toString()), strings(s.optJSONArray("p")?.toString()),
                strings(s.optJSONArray("m")?.toString()), strings(s.optJSONArray("i")?.toString()))
        }
    }

    companion object {
        private const val ASSET = "models/dictionary.db"

        /** Rang de fréquence du premier kanji de l'entrée ; e.kanji commence par [["買う", … */
        private const val FREQUENCY = "(SELECT k.freq FROM kanji k WHERE k.literal = substr(e.kanji, 4, 1))"
        private const val HOMOPHONES =
            "CASE WHEN e.kanji = '[]' OR instr(e.senses_en, '\"uk\"') > 0 THEN 0 ELSE COALESCE(freq, 9999) END"

        private val mutex = Mutex()
        private var instance: Dictionary? = null

        /** Dictionnaire commun à toute l'appli, ouvert à la première demande. */
        suspend fun shared(context: Context): Dictionary = mutex.withLock {
            instance ?: withContext(Dispatchers.IO) { open(context) }.also { instance = it }
        }

        /** Copie la base depuis l'APK (compressée) à la 1re utilisation ou après une mise à jour. */
        private fun open(context: Context): Dictionary {
            val file = File(context.noBackupFilesDir, "dictionary.db")
            val stamp = File(context.noBackupFilesDir, "dictionary.version")
            val version = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime.toString()
            if (!file.exists() || !stamp.exists() || stamp.readText() != version) {
                val tmp = File(file.path + ".tmp")
                context.assets.open(ASSET).use { input -> tmp.outputStream().use { input.copyTo(it) } }
                tmp.renameTo(file)
                stamp.writeText(version)
            }
            return Dictionary(SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY))
        }

        private val TAG_FR = mapOf(
            "n" to "nom", "pn" to "pronom", "n-suf" to "suffixe nominal", "n-pref" to "préfixe nominal",
            "n-adv" to "nom adverbial", "n-t" to "nom temporel", "n-pr" to "nom propre",
            "v1" to "verbe ichidan", "vs" to "verbe en する", "vs-i" to "verbe en する",
            "vk" to "verbe irrégulier 来る", "vz" to "verbe en ずる", "vt" to "transitif", "vi" to "intransitif",
            "v1-s" to "verbe ichidan (くれる)", "vs-s" to "verbe en する (spécial)",
            "adj-i" to "adjectif en -i", "adj-ix" to "adjectif en -i (いい/よい)", "adj-na" to "adjectif en -na",
            "adj-no" to "nom + の (qualificatif)", "adj-pn" to "déterminant", "adj-t" to "adjectif en -taru",
            "adj-f" to "qualificatif", "adv" to "adverbe", "adv-to" to "adverbe + と", "aux" to "auxiliaire",
            "aux-v" to "verbe auxiliaire", "aux-adj" to "adjectif auxiliaire", "conj" to "conjonction",
            "cop" to "copule", "ctr" to "compteur", "exp" to "expression", "int" to "interjection",
            "num" to "nombre", "pref" to "préfixe", "prt" to "particule", "suf" to "suffixe", "unc" to "non classé",
            "uk" to "surtout en kana", "uK" to "surtout en kanji", "arch" to "archaïque", "obs" to "vieilli",
            "col" to "familier", "hon" to "honorifique (sonkeigo)", "hum" to "humble (kenjōgo)",
            "pol" to "poli (teineigo)", "sl" to "argot", "vulg" to "vulgaire", "male" to "masculin",
            "fem" to "féminin", "abbr" to "abréviation", "id" to "expression idiomatique",
            "on-mim" to "onomatopée", "yoji" to "expression en 4 kanji", "rare" to "rare",
            "joc" to "humoristique", "derog" to "péjoratif", "form" to "soutenu", "poet" to "poétique",
            "chn" to "langage enfantin", "sens" to "sensible", "person" to "nom de personne", "place" to "lieu",
        )

        private val TAG_EN = mapOf(
            "n" to "noun", "pn" to "pronoun", "n-suf" to "noun suffix", "n-pref" to "noun prefix",
            "n-adv" to "adverbial noun", "n-t" to "temporal noun", "n-pr" to "proper noun",
            "v1" to "ichidan verb", "vs" to "する verb", "vs-i" to "する verb",
            "vk" to "irregular verb 来る", "vz" to "ずる verb", "vt" to "transitive", "vi" to "intransitive",
            "v1-s" to "ichidan verb (くれる)", "vs-s" to "する verb (special)",
            "adj-i" to "i-adjective", "adj-ix" to "i-adjective (いい/よい)", "adj-na" to "na-adjective",
            "adj-no" to "noun + の (modifier)", "adj-pn" to "adnominal", "adj-t" to "taru-adjective",
            "adj-f" to "prenominal", "adv" to "adverb", "adv-to" to "adverb + と", "aux" to "auxiliary",
            "aux-v" to "auxiliary verb", "aux-adj" to "auxiliary adjective", "conj" to "conjunction",
            "cop" to "copula", "ctr" to "counter", "exp" to "expression", "int" to "interjection",
            "num" to "numeric", "pref" to "prefix", "prt" to "particle", "suf" to "suffix", "unc" to "unclassified",
            "uk" to "usually kana", "uK" to "usually kanji", "arch" to "archaic", "obs" to "obsolete",
            "col" to "colloquial", "hon" to "honorific (sonkeigo)", "hum" to "humble (kenjōgo)",
            "pol" to "polite (teineigo)", "sl" to "slang", "vulg" to "vulgar", "male" to "male speech",
            "fem" to "female speech", "abbr" to "abbreviation", "id" to "idiom",
            "on-mim" to "onomatopoeia", "yoji" to "four-kanji idiom", "rare" to "rare",
            "joc" to "jocular", "derog" to "derogatory", "form" to "formal", "poet" to "poetic",
            "chn" to "children's language", "sens" to "sensitive", "person" to "person's name", "place" to "place name",
        )
    }
}
