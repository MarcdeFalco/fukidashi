package dev.marc.japanesehelper.core.text

/** Entrée du dictionnaire et le sens retenu, en anglais et, s'il existe, en français. */
data class EntrySense(val entry: DictEntry, val en: Sense, val fr: Sense?)

/** Tournure du dictionnaire faite de plusieurs mots (身を寄せる, かもしれない), sous sa forme [key]. */
data class Expression(val key: String, val meaning: EntrySense)

/** Ce qu'une terminaison ou une particule apporte au mot : 〜た = passé. */
data class Role(val pattern: String, private val fr: String, private val en: String) {
    fun meaning(lang: Lang) = if (lang == Lang.FR) fr else en
}

/**
 * Lecture d'un mot dans la phrase. [senses] : l'entrée qui va le mieux avec sa nature et sa
 * lecture, avec son sens ; plusieurs si l'écriture en kana ne permet pas de trancher (はなす :
 * 話す, 放す…) ; aucune si le mot manque au dictionnaire ou s'il est décrit par [roles].
 * [qualifies] : mot que celui-ci qualifie (寄せた -> 奥州), l'ordre inverse du français.
 */
data class WordReading(
    val word: Word,
    val senses: List<EntrySense> = emptyList(),
    val roles: List<Role> = emptyList(),
    val qualifies: Int? = null,
)

/**
 * Suite de mots lue d'un bloc : un mot et ses particules (義経 + が), ou une tournure de
 * plusieurs mots ([expressionSpans], [grammar]) avec tout ce qu'elle couvre.
 */
data class Block(val words: IntRange, val expressionSpans: List<Pair<IntRange, Expression>> = emptyList(), val grammar: List<GrammarMatch> = emptyList()) {
    /** Mots à détailler : ceux qu'une tournure explique déjà en entier (かもしれない, んだ) sont omis. */
    fun detailed(analysis: Analysis): List<Int> = words.filter { i ->
        val w = analysis.words[i]
        val inExpression = expressionSpans.any { (span, e) -> i in span && !Kana.hasKanji(e.key) }
        // しか〜ない encadre d'autres mots : il ne les explique pas
        val inGrammar = grammar.any { it.point.id !in Grammar.OPEN && w.firstToken >= it.first && w.lastToken <= it.last }
        w.kind != WordKind.SYMBOL && !inExpression && !inGrammar
    }

    val isPhrase get() = expressionSpans.isNotEmpty() || grammar.isNotEmpty()
}

/** Phrase découpée pour la lecture : les blocs dans l'ordre, et la lecture de chaque mot. */
data class Breakdown(val blocks: List<Block>, val words: List<WordReading>) {
    companion object {
        /** Une tournure couvre rarement plus de mots ; au-delà, on multiplie les recherches pour rien. */
        private const val MAX_WORDS = 6

        /** [readings] : lectures corrigées, par indice de mot (voir Dictionary.readings). */
        fun of(analysis: Analysis, dict: WordDictionary, readings: Map<Int, String> = emptyMap()): Breakdown {
            val words = analysis.words
            val expressions = expressions(analysis, dict, readings)
            val spans = expressions.map { Block(it.first, expressionSpans = listOf(it)) } +
                analysis.grammar.mapNotNull { m ->
                    val range = analysis.wordAt(m.first)..analysis.wordAt(m.last)
                    if (range.first < range.last) Block(range, grammar = listOf(m)) else null
                }
            return Breakdown(blocks(words, spans), words.indices.map { read(analysis, it, dict, readings) })
        }

        /** Réunit les tournures qui se chevauchent, puis range les autres mots avec leurs particules. */
        private fun blocks(words: List<Word>, spans: List<Block>): List<Block> {
            val merged = mutableListOf<Block>()
            for (b in spans.sortedBy { it.words.first }) {
                val prev = merged.lastOrNull()
                if (prev != null && b.words.first <= prev.words.last) {
                    merged[merged.lastIndex] = Block(
                        prev.words.first..maxOf(prev.words.last, b.words.last),
                        prev.expressionSpans + b.expressionSpans, prev.grammar + b.grammar,
                    )
                } else {
                    merged += b
                }
            }
            val starts = merged.associateBy { it.words.first }
            val out = mutableListOf<Block>()
            var i = 0
            while (i < words.size) {
                val phrase = starts[i]
                val prev = out.lastOrNull()
                when {
                    phrase != null -> out += phrase
                    words[i].kind == WordKind.SYMBOL -> {}
                    // Particule ou copule : avec le mot qui précède, sauf après une tournure ou une ponctuation
                    words[i].kind in setOf(WordKind.PARTICLE, WordKind.COPULA) && prev != null && !prev.isPhrase && prev.words.last == i - 1 ->
                        out[out.lastIndex] = Block(prev.words.first..i)
                    else -> out += Block(i..i)
                }
                i = (phrase?.words?.last ?: i) + 1
            }
            return out
        }

        // ---------------- Tournures du dictionnaire ----------------

        /** Suites de mots qui forment une entrée à elles seules, les plus longues d'abord, sans chevauchement. */
        private fun expressions(analysis: Analysis, dict: WordDictionary, readings: Map<Int, String>): List<Pair<IntRange, Expression>> = buildList {
            val words = analysis.words
            var i = 0
            while (i < words.size) {
                val limit = (i until minOf(words.size, i + MAX_WORDS)).takeWhile { words[it].kind != WordKind.SYMBOL }.lastOrNull() ?: i
                val found = (limit downTo i + 1).firstNotNullOfOrNull { j ->
                    expression(words, i..j, dict, readings)?.let { i..j to it }
                }
                if (found != null) add(found)
                i = (found?.first?.last ?: i) + 1
            }
        }

        private fun expression(words: List<Word>, range: IntRange, dict: WordDictionary, readings: Map<Int, String>): Expression? {
            val last = words[range.last]
            val start = range.first until range.last
            val prefix = start.joinToString("") { words[it].surface }
            // Lecture du début, pour écarter les homographes : 彼の (かれの) n'est pas 彼の (かの)
            // Particule rattachée au mot d'avant : さっぱり + とした n'est pas とする (« essayer de »)
            val first = words[range.first]
            val afterAdverb = first.surface == "と" && words.getOrNull(range.first - 1)?.kind == WordKind.ADVERB
            if (first.surface in setOf("を", "が", "は") || afterAdverb) return null
            val read = start.map { readings[it] ?: words[it].reading }.let { r -> if (null in r) null else Kana.toHiragana(r.joinToString("")) }
            for (key in listOf(prefix + last.surface, prefix + last.lemma).distinct()) {
                for (entry in dict.lookup(key)) {
                    if (read != null && entry.kana.none { Kana.toHiragana(it).startsWith(read) }) continue
                    val sense = entry.senses.filter { accepts(it, entry, key, last) }
                        // 誰も : « personne » dans une phrase négative, « tout le monde » sinon
                        .minByOrNull { if (negativeOnly(it) == negatedAfter(words, range.last)) 0 else 1 } ?: continue
                    return Expression(key, EntrySense(entry, sense, entry.sensesFr.firstOrNull().takeIf { !negativeOnly(sense) }))
                }
            }
            return null
        }

        /** Écarte les rencontres fortuites : は + な n'est pas 花, 本 + の n'est pas ほんの. */
        private fun accepts(sense: Sense, entry: DictEntry, key: String, last: Word): Boolean {
            val set = sense.pos.any { it == "exp" }
            return when {
                !Kana.hasKanji(key) -> key.length >= 3 && (entry.kanji.isEmpty() || "uk" in sense.misc || set) &&
                    (set || entry.common && sense.pos.any { it in setOf("prt", "conj", "adv", "aux", "aux-v", "aux-adj") })
                last.kind == WordKind.PARTICLE || last.kind == WordKind.COPULA -> set || sense.pos.any { it in setOf("adv", "conj") }
                else -> true
            }
        }

        // ---------------- Mot par mot ----------------

        private fun read(analysis: Analysis, index: Int, dict: WordDictionary, readings: Map<Int, String>): WordReading {
            val word = analysis.words[index]
            val roles = roles(analysis, word)
            // の, ん qui font un nom d'une proposition : décrits par la grammaire
            val nominal = word.head.pos2 == "非自立" && word.head.surface in setOf("の", "ん")
            val toolWord = word.kind in setOf(WordKind.SYMBOL, WordKind.COPULA) || nominal || word.kind == WordKind.PARTICLE && roles.isNotEmpty()
            return WordReading(word, if (toolWord) emptyList() else senses(analysis, index, dict, readings), roles, qualified(analysis.words, index))
        }

        /** Terminaisons et particules : le point de grammaire s'il y en a un, sinon la description du morceau. */
        private fun roles(analysis: Analysis, word: Word): List<Role> = buildList {
            val inside = analysis.grammar.filter { it.first >= word.firstToken && it.last <= word.lastToken }
            var t = word.firstToken
            while (t <= word.lastToken) {
                val match = inside.filter { it.first == t }.maxByOrNull { it.last }
                if (match != null) {
                    val p = match.point
                    add(Role(p.text(Lang.FR).pattern, p.text(Lang.FR).title, p.text(Lang.EN).title))
                } else {
                    val token = analysis.tokens[t]
                    if (token !== word.head) Inflection.describe(token)?.let { add(Role(it.label, it.meaning(Lang.FR), it.meaning(Lang.EN))) }
                }
                t = (match?.last ?: t) + 1
            }
            val last = word.tokens.last()
            if (last.pos1 == "形容詞" && last.conjForm.startsWith("連用") && last.surface.endsWith("く")) {
                add(Role("〜く", "forme adverbiale (« -ment ») ou liaison", "adverbial form (\"-ly\") or linking"))
            }
        }

        /** Entrées et sens les plus vraisemblables : même nature, même lecture, puis l'ordre de JMdict. */
        private fun senses(analysis: Analysis, index: Int, dict: WordDictionary, readings: Map<Int, String>): List<EntrySense> {
            val word = analysis.words[index]
            // Un nom n'a pas de sens à donner : よつば n'est pas le trèfle
            if (word.name != null) return emptyList()
            val head = word.head
            // 三千円 : la définition de 三 seul n'aiderait pas
            val parts = if (word.kind == WordKind.NUMBER) emptyList() else listOf(head.baseForm.takeIf { it != "*" } ?: head.surface, head.surface)
            for (key in (listOf(word.lemma, word.surface) + parts + listOfNotNull(potentialBase(head))).distinct()) {
                val kana = !Kana.hasKanji(key)
                val entries = dict.lookup(key, if (kana) 20 else 6)
                val order = order(analysis, index, readings[index] ?: word.reading, key)
                val best = entries.flatMap { e -> e.senses.map { e to it } }.minWithOrNull(order) ?: continue
                // Une particule ou un auxiliaire décrit de travers gêne plus qu'une ligne vide
                if (word.kind == WordKind.PARTICLE && best.second.pos.none { fits(it, word.kind) }) return emptyList()
                fun meaning(e: DictEntry, en: Sense) = EntrySense(
                    e, en,
                    // Sens négatif sans équivalent français : mieux vaut l'anglais qu'un sens faux (さっぱり)
                    e.sensesFr.map { e to it }.minWithOrNull(order)?.second?.takeIf { !negativeOnly(en) || negativeOnly(it) },
                )
                val first = meaning(best.first, best.second)
                // かく : 掻く s'écrit souvent en kana, mais 書く est bien plus courant
                // みち : 海驢 (otarie) s'écrit en kana, mais personne n'en parle ; 道 est courant
                val rival = { e: DictEntry ->
                    when (word.kind) {
                        WordKind.VERB -> key !in KANA_VERBS && (e.frequency ?: UNRANKED) < (best.first.frequency ?: UNRANKED)
                        // こわい : 強い (dur) s'écrit en kana, mais 怖い est bien plus courant
                        WordKind.I_ADJECTIVE -> e.common && !best.first.common
                        WordKind.NOUN -> e.common && (!best.first.common || !mainReading(best.first, key) && mainReading(e, key))
                        else -> false
                    }
                }
                val kanaWord = usuallyKana(best.first)
                val need = entries.firstOrNull { "要る" in it.kanji }?.takeIf { head.surface == "いる" && word.tokens.size == 1 }
                if (need != null) return listOf(first, meaning(need, need.senses.first()))
                if (!kana) return listOf(first)
                // かって : 買う, mais peut-être 勝つ
                val twin = VERB_TWINS[head.surface]?.takeIf { word.kind == WordKind.VERB && it != key }?.let { base ->
                    dict.lookup(base, 20).firstOrNull { it.common && !usuallyKana(it) && it.senses.any { s -> s.pos.any { p -> p.startsWith("v5") } } }
                }?.let { meaning(it, it.senses.first()) }
                // なにいってるの : 言う plutôt que 行く
                if (twin != null && head.surface == "いっ") {
                    val said = analysis.words.getOrNull(index - 1)?.surface in SAID
                    return if (said) listOf(twin, first) else listOf(first, twin)
                }
                if (twin == null && kanaWord && entries.none(rival)) return listOf(first)
                // Écrit en kana alors qu'il s'écrit d'habitude en kanji : tous les homophones courants de même nature
                val others = entries.filter { it.id != best.first.id && it.common && !usuallyKana(it) && (!kanaWord || rival(it)) && (word.kind != WordKind.NOUN || mainReading(it, key)) }.mapNotNull { e ->
                    e.senses.map { e to it }.minWithOrNull(order)
                        ?.takeIf { (_, s) -> s.pos.any { fits(it, word.kind) } && conjugates(s, head) }?.let { meaning(e, it.second) }
                }.let { found ->
                    // Verbes : la fréquence du dictionnaire ne dit rien des formes conjuguées, on les garde
                    if (word.kind == WordKind.VERB) return@let found
                    val top = (found.map { it.entry } + best.first).mapNotNull { it.frequency }.minOrNull()
                    found.filterNot { WordFrequency.negligible(it.entry.frequency, top) }
                }
                return when {
                    twin != null -> listOf(first) + others.take(1) + twin
                    !kanaWord -> listOf(first) + others.take(2)
                    word.kind in setOf(WordKind.NOUN, WordKind.I_ADJECTIVE) && others.isNotEmpty() -> others.take(3)
                    else -> others.take(2) + first
                }
            }
            return emptyList()
        }

        /** のれる (pouvoir monter) n'est pas dans JMdict : on cherche のる. */
        private fun potentialBase(head: Token): String? {
            val base = head.baseForm
            if (!head.conjType.startsWith("一段") || base.length < 3 || !base.endsWith("る")) return null
            val row = "えけげせてねべめれ".indexOf(base[base.length - 2])
            return if (row < 0) null else base.dropLast(2) + "うくぐすつぬぶむる"[row]
        }

        /** Verbes-outils : écrits en kana, ils n'ont pas d'homophone à craindre (くれる n'est pas 暮れる). */
        private val KANA_VERBS = setOf("くれる", "いる", "ある", "する", "なる", "やる", "できる", "もらう", "いただく", "くださる")

        /** Autre verbe possible derrière une même forme en っ ou ん. */
        private val VERB_TWINS = mapOf("かっ" to "かつ", "よん" to "よぶ", "たっ" to "たつ", "うっ" to "うつ", "おっ" to "おる", "いっ" to "いう", "あっ" to "あう")

        private val SAID = setOf("なに", "何", "なんて", "なんと", "って", "と", "を", "そう", "こう")

        private const val UNRANKED = 9999

        /** はし est la lecture normale de 橋, et une lecture secondaire de 嘴 (くちばし). */
        private fun mainReading(e: DictEntry, key: String) = e.kana.firstOrNull() == key

        private fun usuallyKana(e: DictEntry) = e.kanji.isEmpty() || e.senses.any { "uk" in it.misc }

        /** Classement des sens possibles d'un mot, le plus vraisemblable d'abord. */
        private fun order(analysis: Analysis, index: Int, reading: String?, key: String): Comparator<Pair<DictEntry, Sense>> {
            val word = analysis.words[index]
            val afterWo = analysis.words.getOrNull(index - 1)?.surface == "を"
            val negated = negatedAfter(analysis.words, index)
            return compareBy(
                { (_, s) -> if (s.pos.any { fits(it, word.kind) }) 0 else 1 },
                // いる (être, ichidan) n'est pas 要る (falloir, godan)
                { (_, s) -> if (conjugates(s, word.head)) 0 else 1 },
                { (e, _) -> if (Kana.hasKanji(key) || usuallyKana(e)) 0 else 1 },
                { (e, _) -> if (key != word.surface || reading == null || e.kana.any { Kana.toHiragana(it) == reading }) 0 else 1 },
                { (_, s) -> if (afterWo && "vi" in s.pos && "vt" !in s.pos) 1 else 0 },
                // さっぱり, あまり, 全然 : le sens change si la phrase est négative
                { (_, s) -> if (negativeOnly(s) == negated) 0 else if (negated) 1 else 2 },
                { (_, s) -> if (s.misc.any { it in setOf("arch", "obs", "rare") }) 1 else 0 },
                // うみ : 海 plutôt que 生み, nom tiré d'un verbe
                { (e, _) -> if (word.kind == WordKind.NOUN && !Kana.hasKanji(key) && e.kanji.firstOrNull()?.last()?.let { it in 'ぁ'..'ゖ' } == true) 1 else 0 },
            )
        }

        private fun negatedAfter(words: List<Word>, index: Int) = words.drop(index + 1).flatMap { it.tokens }
            .any { it.pos1 == "助動詞" && it.baseForm in setOf("ない", "ぬ", "ん") || it.pos1 == "形容詞" && it.baseForm == "ない" }

        private fun negativeOnly(s: Sense) = s.info.any { "with neg" in it } || s.glosses.any { "(not)" in it || "with neg" in it || "forme négative" in it }

        /** Même groupe de conjugaison que celui reconnu par Kuromoji (toujours vrai pour les autres mots). */
        private fun conjugates(s: Sense, head: Token): Boolean = when {
            head.pos1 != "動詞" -> true
            // いる seul : Kuromoji hésite entre 要る et 居る, de loin le plus courant
            head.surface == "いる" -> "v1" in s.pos
            head.conjType.startsWith("一段") -> s.pos.any { it.startsWith("v1") }
            head.conjType.startsWith("五段") -> s.pos.any { it.startsWith("v5") }
            head.conjType.startsWith("サ変") -> s.pos.any { it.startsWith("vs") }
            head.conjType.startsWith("カ変") -> s.pos.any { it == "vk" }
            else -> true
        }

        private fun fits(pos: String, kind: WordKind) = when (kind) {
            WordKind.VERB -> pos.startsWith("v") || pos == "aux-v"
            WordKind.I_ADJECTIVE -> pos.startsWith("adj-i") || pos == "aux-adj"
            WordKind.NA_ADJECTIVE -> pos == "adj-na"
            WordKind.NOUN, WordKind.PROPER_NOUN -> pos.startsWith("n") && pos != "num" || pos == "adj-no"
            WordKind.PRONOUN -> pos == "pn"
            WordKind.NUMBER -> pos == "num" || pos == "ctr"
            WordKind.ADVERB -> pos.startsWith("adv")
            WordKind.ADNOMINAL -> pos == "adj-pn" || pos == "adj-f"
            WordKind.PARTICLE -> pos == "prt"
            WordKind.CONJUNCTION -> pos == "conj"
            WordKind.INTERJECTION -> pos == "int"
            WordKind.PREFIX -> pos == "pref"
            else -> true
        }

        /** Verbe, adjectif ou déterminant juste devant un nom : il le qualifie (寄せた奥州, 強大な軍事力). */
        private fun qualified(words: List<Word>, index: Int): Int? {
            val word = words[index]
            val next = words.getOrNull(index + 1) ?: return null
            if (next.kind !in setOf(WordKind.NOUN, WordKind.PROPER_NOUN, WordKind.PRONOUN)) return null
            // こと, の, はず… : tournure, pas un nom à part entière
            if (next.head.pos2 == "非自立") return null
            val linked = when (word.kind) {
                WordKind.ADNOMINAL -> true
                WordKind.VERB, WordKind.I_ADJECTIVE, WordKind.NA_ADJECTIVE -> word.tokens.last().conjForm in setOf("基本形", "体言接続")
                else -> false
            }
            return if (linked) index + 1 else null
        }
    }
}
