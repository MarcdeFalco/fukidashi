package dev.marc.japanesehelper.core.text

/**
 * Noms de personnages. Le dictionnaire ignore ceux d'un manga : よつば devient よ (particule) + つば
 * (« salive »). On les repère d'abord ([find]), puis on analyse la phrase avec un nom de famille connu à
 * leur place ([STAND_IN]) : les mots voisins sont alors compris comme autour d'un vrai nom.
 */
internal object Names {
    private const val STAND_IN = "田中"
    private val HONORIFIC = Regex("ちゃん|さん|くん")

    /** とーちゃん, おかーさん : l'allongement manga d'un mot de famille, un nom commun que Kuromoji ignore. */
    private val KIN = Regex("お?(とー|かー|にー|ねー|じー|ばー)(ちゃん|さん)")
    private val LONG = mapOf("と" to "とう", "か" to "かあ", "に" to "にい", "ね" to "ねえ", "じ" to "じい", "ば" to "ばあ")

    /** Formes qui peuvent suivre un nom, quand Kuromoji a mal coupé juste après lui. */
    private val AFTER = listOf("ちゃん", "さん", "くん", "は", "が", "も", "を", "に", "の", "と", "で", "へ", "って", "だ", "や")

    /** Morceaux de [text] ; [known] : noms retenus par le lecteur ; [original] : découpage avec le seul dictionnaire d'origine. */
    fun tokenize(text: String, known: Set<String>, original: (String) -> List<Token>, tokenize: (String) -> List<Token>): List<Token> {
        val best = tokenize(text)
        // Les mots ajoutés au dictionnaire cachent les coupures absurdes qui trahissent un nom
        val plain = original(text)
        val spans = find(text, plain, Pieces(best), known)
        if (spans.isEmpty()) return best
        val replaced = StringBuilder()
        val standIns = mutableMapOf<Int, IntRange>()
        var from = 0
        for (s in spans) {
            replaced.append(text, from, s.first)
            standIns[replaced.length] = s
            replaced.append(STAND_IN)
            from = s.last + 1
        }
        replaced.append(text, from, text.length)
        var at = 0
        var placed = 0
        val tokens = tokenize(replaced.toString()).map { t ->
            val span = standIns[at].takeIf { t.surface == STAND_IN }
            at += t.surface.length
            if (span == null) t else token(text.substring(span), reading(span, plain)).also { placed++ }
        }
        if (placed == spans.size) return tokens
        // Le nom de remplacement s'est mêlé à ses voisins : on analyse les morceaux un à un
        return buildList {
            var start = 0
            for (s in spans) {
                if (s.first > start) addAll(tokenize(text.substring(start, s.first)))
                add(token(text.substring(s), reading(s, plain)))
                start = s.last + 1
            }
            if (start < text.length) addAll(tokenize(text.substring(start)))
        }
    }

    private fun token(surface: String, reading: String?): Token {
        val kin = KIN.matchEntire(surface) ?: return name(surface, reading)
        val prefix = if (surface.startsWith("お")) "お" else ""
        return Token(surface, "名詞", "一般", "*", "*", "*", prefix + LONG.getValue(kin.groupValues[1].take(1)) + kin.groupValues[2], surface)
    }

    private fun name(surface: String, reading: String?) =
        Token(surface, "名詞", "固有名詞", "人名", "*", "*", surface, reading ?: Kana.toHiragana(surface).takeIf { it.all(Kana::isKana) }, isName = true)

    /** Lecture d'un nom en kanji, si l'analyse d'origine le coupait aux mêmes endroits. */
    private fun reading(span: IntRange, plain: List<Token>): String? {
        val inside = Pieces(plain).within(span.first, span.last + 1) ?: return null
        return inside.map { it.reading ?: return null }.joinToString("")
    }

    /** Morceaux et leur place dans le texte. */
    private class Pieces(val tokens: List<Token>) {
        val starts = tokens.runningFold(0) { at, t -> at + t.surface.length }
        fun cutAt(i: Int) = starts.binarySearch(i) >= 0
        fun indexAt(i: Int) = starts.binarySearch(i).let { if (it >= 0) it else -it - 2 }.coerceAtMost(tokens.lastIndex)

        /** Un mot courant commence avec [span] et le couvre : か + ぞく n'est pas un nom, mais かぞく (famille). */
        fun isWord(span: IntRange) = cutAt(span.first) && starts[indexAt(span.first) + 1] > span.last

        /** Morceaux couvrant exactement [from] (inclus) à [to] (exclu), null si une limite tombe dans un morceau. */
        fun within(from: Int, to: Int): List<Token>? {
            val a = starts.binarySearch(from)
            val b = starts.binarySearch(to)
            return if (a >= 0 && b >= 0) tokens.subList(a, b) else null
        }
    }

    private fun find(text: String, plain: List<Token>, best: Pieces, known: Set<String>): List<IntRange> {
        if (plain.isEmpty()) return emptyList()
        val pieces = Pieces(plain)
        val spans = mutableListOf<IntRange>()
        fun add(s: IntRange) {
            if (spans.none { s.first <= it.last && it.first <= s.last }) spans += s
        }
        KIN.findAll(text).forEach { if (pieces.cutAt(it.range.first)) add(it.range) }
        // Noms retenus, les plus longs d'abord ; un nom court, jamais au milieu d'un mot (えな dans 見えない)
        for (n in known.filter { it.isNotBlank() }.sortedByDescending { it.length }) {
            var i = text.indexOf(n)
            while (i >= 0) {
                val end = i + n.length
                if (n.length >= 3 || (pieces.cutAt(i) || best.cutAt(i)) && (pieces.cutAt(end) || best.cutAt(end) || AFTER.any { text.startsWith(it, end) })) add(i until end)
                i = text.indexOf(n, i + 1)
            }
        }
        HONORIFIC.findAll(text).forEach { m -> beforeHonorific(text, pieces, m.range)?.let(::add) }
        plain.indices.forEach { i -> atClauseStart(pieces, i)?.takeUnless { best.isWord(it) }?.let(::add) }
        return spans.sortedBy { it.first }
    }

    private fun Token.isSymbol() = pos1 == "記号" || surface.none { it.isLetterOrDigit() }
    private fun Token.unknown() = pos1 == "名詞" && baseForm == "*"

    /** あ, よ : un cri d'une syllabe, collé au mot suivant, est plutôt le début d'un nom (あ + さぎちゃん). */
    private fun Token.isCry() = surface.length == 1 && (pos1 == "感動詞" || pos2 == "間投")

    /** Ce qui ne peut pas commencer une proposition : signe que Kuromoji a haché un nom. */
    private fun Token.cannotStart() = pos1 in setOf("助詞", "助動詞", "フィラー") || isCry() || pos2 in setOf("接尾", "非自立") || unknown()

    /** あさぎちゃん, ふうかさん : nom devant ちゃん, さん, くん, quand l'analyse n'a pas de sens. */
    private fun beforeHonorific(text: String, p: Pieces, honorific: IntRange): IntRange? {
        val h = p.indexAt(honorific.first)
        val suffix = p.tokens[h]
        val chan = suffix.surface == "ちゃんと" && p.starts[h] == honorific.first
        // たくさん, おじさん, 三 (さん) : de vrais mots ; 行くんだ : pas de くん
        val real = !chan && !suffix.unknown()
        if (real && (p.starts[h + 1] != honorific.last + 1 || suffix.pos2 == "数")) return null
        if (real && suffix.surface.length > honorific.last - honorific.first + 2) return null
        // Prénom inconnu en un seul morceau : ルフィ + さん
        val before = p.tokens.getOrNull(h - 1)
        if (p.starts[h] == honorific.first && before?.unknown() == true && before.surface.length >= 2) return p.starts[h - 1] until honorific.first
        var s = honorific.first
        while (s > 0 && (text[s - 1] in 'ぁ'..'ゖ' || text[s - 1] == 'ー')) s--
        if (!p.cutAt(s)) return null
        var first = p.indexAt(s)
        // 今日はふうかさん : après un mot en kanji, la particule n'est pas dans le nom
        if (first > 0 && !p.tokens[first - 1].isSymbol()) while (first < h && p.tokens[first].pos1 in setOf("助詞", "助動詞")) first++
        // もう, ねえ, あの… avant le nom
        while (first < h && p.tokens[first].let { it.pos1 in setOf("副詞", "接続詞", "連体詞") || it.pos1 in setOf("感動詞", "フィラー") && it.surface.length > 1 }) first++
        s = p.starts[first]
        if (honorific.first - s !in 2..5) return null
        val broken = p.tokens[first].cannotStart() ||
            !chan && p.starts[h] == honorific.first && before != null && before.pos1 in setOf("助詞", "助動詞")
        return if (broken) s until honorific.first else null
    }

    /** よ + つば en tête : une particule finale n'ouvre pas une phrase, c'est le début d'un nom. */
    private fun atClauseStart(p: Pieces, i: Int): IntRange? {
        val t = p.tokens[i]
        val rest = p.tokens.getOrNull(i + 1) ?: return null
        if (i > 0 && !p.tokens[i - 1].isSymbol()) return null
        if (t.surface.length != 1 || t.pos2 != "終助詞" && t.pos2 != "間投") return null
        if (rest.pos1 != "名詞" || rest.pos2 !in setOf("一般", "固有名詞", "サ変接続") || rest.surface.length !in 2..3 || rest.surface.any { it !in 'ぁ'..'ゖ' && it != 'ー' }) return null
        return p.starts[i] until p.starts[i + 2]
    }
}
