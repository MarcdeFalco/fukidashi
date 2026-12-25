package dev.marc.japanesehelper.core.text

import com.atilika.kuromoji.TokenizerBase
import com.atilika.kuromoji.dict.CharacterDefinitions
import com.atilika.kuromoji.dict.ConnectionCosts
import com.atilika.kuromoji.dict.TokenInfoDictionary
import com.atilika.kuromoji.dict.UnknownDictionary
import com.atilika.kuromoji.ipadic.Tokenizer
import com.atilika.kuromoji.trie.DoubleArrayTrie
import com.atilika.kuromoji.util.SimpleResourceResolver
import com.atilika.kuromoji.viterbi.ViterbiBuilder
import com.atilika.kuromoji.viterbi.ViterbiNode
import com.atilika.kuromoji.viterbi.ViterbiSearcher
import java.util.zip.GZIPInputStream

/**
 * Découpage en morceaux avec le dictionnaire de Kuromoji (IPADIC), mais une recherche à nous.
 *
 * IPADIC vient de textes de presse : beaucoup de mots courants n'y sont qu'en kanji (学校, 母, 側), et une
 * bulle tout en hiragana tombe en miettes (がっ|こう, は|は). On ajoute donc, pour chaque suite de kana, les
 * mots courants qui se lisent ainsi (kana.bin), et l'on pénalise les suites que la grammaire
 * exclut (が + わ). Le chemin le moins coûteux l'emporte, comme dans Kuromoji.
 */
internal class Segmenter {
    private val resolver = SimpleResourceResolver(Tokenizer::class.java)
    private val dictionary = TokenInfoDictionary.newInstance(resolver)
    private val unknown = UnknownDictionary.newInstance(resolver, CharacterDefinitions.newInstance(resolver), FEATURES)
    private val connections = ConnectionCosts.newInstance(resolver)
    private val lattice = ViterbiBuilder(DoubleArrayTrie.newInstance(resolver), dictionary, unknown, null, TokenizerBase.Mode.NORMAL)
    private val searcher = ViterbiSearcher(TokenizerBase.Mode.NORMAL, connections, unknown, emptyList())
    private val readings: Map<String, String> = loadReadings()

    /** Morceau possible, commençant à [start]. [base] : forme du dictionnaire en kana, pour un mot ajouté. */
    private class Node(val start: Int, val surface: String, val left: Int, val right: Int, val cost: Int, val features: Array<String>, val known: Boolean, val base: String?) {
        val end get() = start + surface.length
        var total = Int.MAX_VALUE
        var previous: Node? = null
        /** Coût du meilleur chemin de la fin de ce morceau à la fin du texte. */
        var after = Int.MAX_VALUE
        var next: Node? = null
        /** Verbes qui commencent au même endroit. */
        var verbs: Set<String> = emptySet()
        val pos1: String get() = features[0]
        val pos2: String get() = features[1]
        val lemma: String get() = base ?: features.getOrElse(6) { "*" }
        val form: String get() = features.getOrElse(5) { "*" }
    }

    /** Découpage de Kuromoji lui-même, sans mots ni règles ajoutés : il sert à repérer les noms (voir Names). */
    fun original(text: String): List<Token> = clauses(text).flatMap { clause ->
        searcher.search(lattice.build(clause)).filter { it.wordId >= 0 }.map { token(it.surface, features(it), null) }
    }

    fun tokenize(text: String): List<Token> = clauses(text).flatMap { search(it).first }

    /** Autres découpages presque aussi vraisemblables que celui de [tokenize], le plus proche d'abord. */
    fun alternatives(text: String): List<List<Token>> {
        val searches = clauses(text).map(::search)
        return searches.flatMapIndexed { i, (_, others) ->
            others.map { (gap, tokens) -> gap to searches.flatMapIndexed { j, s -> if (i == j) tokens else s.first } }
        }.sortedBy { it.first }.map { it.second }
    }

    /** Comme Kuromoji, une recherche par proposition : la ponctuation remet le contexte à zéro. */
    private fun clauses(text: String) = text.split(CLAUSE_END).filter { it.isNotEmpty() }

    private fun features(n: ViterbiNode): Array<String> =
        if (n.type == ViterbiNode.Type.KNOWN) dictionary.getAllFeaturesArray(n.wordId) else unknown.getAllFeaturesArray(n.wordId)

    /** Meilleur découpage, et les autres avec leur surcoût. */
    private fun search(text: String): Pair<List<Token>, List<Pair<Int, List<Token>>>> {
        val ending = Array(text.length + 1) { mutableListOf<Node>() }
        val start = Node(0, "", 0, 0, 0, Array(FEATURES) { "*" }, true, null).apply { total = 0 }
        ending[0] += start
        var unknownEnd = 0
        for (i in text.indices) {
            if (ending[i].isEmpty()) continue
            var nodes = nodesAt(text, i)
            // Comme Kuromoji : pas de mot inconnu qui commence au milieu d'un autre
            if (unknownEnd > i) nodes = nodes.filter { it.known }
            nodes.forEach { if (!it.known) unknownEnd = maxOf(unknownEnd, it.end) }
            val verbs = nodes.filter { it.pos1 == "動詞" && it.pos2 == "自立" }.mapTo(HashSet()) { it.surface }
            for (node in nodes) {
                node.verbs = verbs
                for (p in ending[i]) {
                    val total = p.total + connections.get(p.right, node.left) + node.cost + penalty(p, node)
                    if (total < node.total) {
                        node.total = total
                        node.previous = p
                    }
                }
                ending[node.end] += node
            }
        }
        val last = ending[text.length].minByOrNull { it.total + connections.get(it.right, 0) } ?: return original(text) to emptyList()
        val best = generateSequence(last) { it.previous }.takeWhile { it !== start }.toList().asReversed()
        return best.map(::token) to others(ending, best, last.total + connections.get(last.right, 0))
    }

    /** Pour chaque coupure de [best], le meilleur découpage qui ne coupe pas là, s'il coûte à peine plus. */
    private fun others(ending: Array<MutableList<Node>>, best: List<Node>, cost: Int): List<Pair<Int, List<Token>>> {
        val end = ending.lastIndex
        val starting = ending.flatMap { it }.filter { it.surface.isNotEmpty() }.groupBy { it.start }
        for (i in end downTo 1) for (n in ending[i]) {
            if (i == end) n.after = connections.get(n.right, 0)
            else for (next in starting[i].orEmpty()) {
                if (next.after == Int.MAX_VALUE) continue
                val after = connections.get(n.right, next.left) + next.cost + penalty(n, next) + next.after
                if (after < n.after) {
                    n.after = after
                    n.next = next
                }
            }
        }
        val nodes = starting.values.flatten().filter { it.after != Int.MAX_VALUE }
        return best.drop(1).mapNotNull { cut ->
            val across = nodes.filter { it.start < cut.start && it.end > cut.start }.minByOrNull { it.total + it.after } ?: return@mapNotNull null
            val gap = across.total + across.after - cost
            if (gap > DOUBT) return@mapNotNull null
            val before = generateSequence(across) { it.previous }.takeWhile { it.surface.isNotEmpty() }.toList().asReversed()
            gap to (before + generateSequence(across.next) { it.next }).map(::token)
        }
    }

    private fun token(n: Node) = token(n.surface, n.features, n.base)

    private fun token(surface: String, features: Array<String>, base: String?): Token {
        fun f(i: Int) = features.getOrElse(i) { "*" }
        val reading = if (base != null) surface else f(7).takeIf { it != "*" }?.let(Kana::toHiragana)
        return Token(surface, f(0), f(1), f(2), f(4), f(5), base ?: f(6), reading)
    }

    private fun nodesAt(text: String, i: Int): List<Node> = buildList {
        val rest = text.substring(i, minOf(text.length, i + MAX_LENGTH))
        // Kuromoji n'examine que les places atteintes par ses propres mots : on l'interroge place par place
        for (n in lattice.build(rest).startIndexArr[1].orEmpty()) {
            if (n == null) continue
            add(Node(i, n.surface, n.leftId, n.rightId, n.wordCost, features(n), n.type == ViterbiNode.Type.KNOWN, null))
        }
        for (length in 1..rest.length) {
            if (!Kana.isKana(rest[length - 1])) break
            val kana = rest.take(length)
            for (field in readings[kana]?.split('\t') ?: continue) {
                val parts = field.split(',')
                val id = parts[0].toInt()
                val cost = dictionary.getWordCost(id) + parts[1].toInt() + ADDED
                add(Node(i, kana, dictionary.getLeftId(id), dictionary.getRightId(id), cost, dictionary.getAllFeaturesArray(id), true, parts.getOrElse(2) { kana }))
            }
        }
    }

    /** Surcoût d'une suite de deux morceaux peu plausible en japonais courant. */
    private fun penalty(p: Node, n: Node): Int {
        var cost = 0
        val opens = p.surface.isEmpty() || p.pos1 == "記号"
        val final = n.pos2 == "終助詞"
        // が + わ : une particule de cas n'est pas suivie d'une particule finale ; 道 + わ non plus sans verbe ni だ
        if (final && p.pos1 == "助詞" && p.pos2 in CASE && n.surface !in AFTER_CASE) cost += IMPOSSIBLE
        if (final && n.surface in AFTER_PREDICATE && p.pos1 == "名詞") cost += IMPOSSIBLE
        // わ + た (わたあめ) : た suit un verbe ou un adjectif
        if (n.pos1 == "助動詞" && n.surface == "た" && p.pos1 in setOf("名詞", "助詞", "感動詞")) cost += IMPOSSIBLE
        // はら + へった (腹減った) : une base en -a attend ない, れる, せる…
        if (p.form.startsWith("未然") && p.pos1 == "動詞" && n.pos1 !in setOf("助動詞", "助詞") && n.pos2 != "接尾") cost += IMPOSSIBLE
        // うみ + いこう (海行こう) : l'auxiliaire いく demande て
        if (n.pos2 == "非自立" && n.lemma in AFTER_TE && p.pos1 == "動詞" && p.form == "連用形") cost += IMPOSSIBLE
        // うみ + に (海に) : un verbe en -i seul avant une particule ou un autre verbe est rare, sauf ～に行く
        if (p.pos1 == "動詞" && p.pos2 == "自立" && p.form == "連用形" && isHiragana(p.surface) && (n.pos2 in CASE || n.pos1 == "動詞" && n.pos2 == "自立")) cost += if (n.pos1 == "動詞") IMPOSSIBLE else if (n.surface == "に") 1000 else 2000
        // みず + のみたい (飲みたい) : みたい suit un nom sans の
        if (n.surface == "みたい" && p.surface == "の") cost += UNLIKELY
        if (n.pos1 == "助動詞" && n.surface == "ず") cost += UNLIKELY // écrit : みず est plutôt 水 que 見ず
        // Après une particule finale, la phrase s'arrête
        if (p.pos2 == "終助詞" && n.pos1 !in setOf("記号", "助詞", "助動詞")) cost += UNLIKELY
        if (opens && n.pos1 in setOf("助詞", "助動詞")) cost += 2000
        // と + おって (通って), は + なす (話す) : un verbe entier vaut mieux qu'une particule et un verbe plus court
        if (n.pos1 == "動詞" && p.pos1 == "助詞" && p.surface + n.surface in p.verbs) cost += 2000
        if (n.surface == "にて" || n.surface == "おって") cost += 2000 // écrit ou formel ; plutôt に + て (手), とおって
        if (n.form == "体言接続特殊２") cost += 4000 // と pour とる : contraction rare
        if (!isHiragana(n.surface)) return cost
        if (!n.known) cost += UNLIKELY
        if (USUAL_VERBS[n.surface] == n.lemma && n.pos1 == "動詞") cost -= UNLIKELY
        if (n.surface.length == 1 && n.pos1 in CONTENT && n.pos2 !in setOf("非自立", "接尾")) cost += 500
        if (n.base != null && n.pos1 == "名詞" && n.surface.length <= 2) cost += 1500 / n.surface.length
        return cost
    }

    private fun loadReadings(): Map<String, String> =
        checkNotNull(Segmenter::class.java.getResourceAsStream("/dev/marc/japanesehelper/core/text/kana.bin")) { "kana.bin manquant" }.use { raw ->
            GZIPInputStream(raw).bufferedReader().useLines { lines -> lines.associate { it.substringBefore('\t') to it.substringAfter('\t') } }
        }

    companion object {
        private const val FEATURES = 9
        private const val MAX_LENGTH = 16
        private val CLAUSE_END = Regex("(?<=[、。])")

        // Coûts réglés sur 396 phrases converties en hiragana (échelle de Kuromoji : un mot coûte ~5 000)
        private const val ADDED = 1000
        private const val IMPOSSIBLE = 6000
        private const val UNLIKELY = 3000

        /** Écart de coût sous lequel deux découpages se valent (voir [alternatives]). */
        private const val DOUBT = 1500

        private val CASE = setOf("格助詞", "係助詞")
        private val AFTER_CASE = setOf("ね", "よ", "さ", "な", "ねえ", "なあ", "の")
        private val AFTER_TE = setOf("いく", "くる", "みる", "おく", "いる", "ある")
        private val AFTER_PREDICATE = setOf("わ", "ぞ", "ぜ")

        /** Formes en っ ou ん partagées par plusieurs verbes, et le plus courant à l'oral : まって vient de まつ, pas de まう. */
        private val USUAL_VERBS = mapOf(
            "まっ" to "まつ", "もっ" to "もつ", "かっ" to "かう", "たっ" to "たつ", "とっ" to "とる", "のっ" to "のる",
            "きっ" to "きる", "しっ" to "しる", "うっ" to "うる", "よん" to "よむ", "のん" to "のむ", "いっ" to "いく",
        )
        private val CONTENT = setOf("名詞", "動詞", "フィラー", "感動詞", "接頭詞", "副詞", "接続詞")

        private fun isHiragana(s: String) = s.all { it in 'ぁ'..'ゖ' || it == 'ー' }
    }
}
