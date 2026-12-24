package dev.marc.japanesehelper.core.text

/** Type de phrase : son nom, à quoi le reconnaître, et un exemple pour le retrouver ailleurs. */
enum class SentenceType(
    private val fr: String, private val en: String,
    private val clueFr: String, private val clueEn: String,
    val example: String, private val exampleFr: String, private val exampleEn: String,
) {
    PROHIBITION(
        "Interdiction", "Prohibition",
        "Regardez la fin du verbe : 〜な collé à la forme du dictionnaire (brutal), 〜ないで (doux), 〜てはいけない (règle).",
        "Look at the end of the verb: 〜な right after the dictionary form (blunt), 〜ないで (soft), 〜てはいけない (rule).",
        "入るな！", "N'entre pas !", "Don't come in!",
    ),
    ORDER(
        "Ordre", "Command",
        "Le verbe final est à l'impératif : -e (待て), -ろ (食べろ), しろ, 来い, ou radical + なさい.",
        "The final verb is in the imperative: -e (待て), -ろ (食べろ), しろ, 来い, or stem + なさい.",
        "早く起きろ！", "Lève-toi vite !", "Get up, quick!",
    ),
    REQUEST(
        "Demande", "Request",
        "Une forme en て à la fin, seule ou suivie de ください, くれ, くれない？, もらえますか.",
        "A て form at the end, alone or followed by ください, くれ, くれない？, もらえますか.",
        "ちょっと待ってください。", "Attendez un peu, s'il vous plaît.", "Please wait a moment.",
    ),
    INVITATION(
        "Proposition, invitation", "Suggestion, invitation",
        "Le verbe finit en 〜よう／〜おう ou 〜ましょう (« allons-y »), ou en 〜ませんか／〜ない？ (« ça te dit ? »). Seul, 〜よう peut aussi dire ce qu'on a décidé de faire.",
        "The verb ends in 〜よう／〜おう or 〜ましょう (\"let's\"), or in 〜ませんか／〜ない？ (\"would you like to?\"). On its own, 〜よう may also state what one has decided to do.",
        "一緒に食べましょう。", "Mangeons ensemble.", "Let's eat together.",
    ),
    WISH(
        "Souhait", "Wish",
        "Radical du verbe + 〜たい : ce qu'on veut faire (〜たくない : ce qu'on ne veut pas). 〜てほしい : ce qu'on veut d'un autre.",
        "Verb stem + 〜たい: what one wants to do (〜たくない: what one doesn't). 〜てほしい: what one wants from someone else.",
        "家に帰りたい。", "Je veux rentrer chez moi.", "I want to go home.",
    ),
    REGRET(
        "Regret", "Regret",
        "〜ば ou 〜たら suivi de よかった : « ç'aurait été bien si ».",
        "〜ば or 〜たら followed by よかった: \"it would have been good if\".",
        "もっと早く来ればよかった。", "J'aurais dû venir plus tôt.", "I should have come earlier.",
    ),
    OBLIGATION(
        "Obligation", "Obligation",
        "Une double négation : 〜なければ／〜なくては + ならない／いけない. À l'oral il ne reste que 〜なきゃ, 〜なくちゃ, 〜ないと. Ou bien 〜べき.",
        "A double negative: 〜なければ／〜なくては + ならない／いけない. In speech only 〜なきゃ, 〜なくちゃ, 〜ないと remains. Or else 〜べき.",
        "もう寝なきゃ。", "Il faut que j'aille dormir.", "I have to go to bed.",
    ),
    PERMISSION(
        "Permission", "Permission",
        "〜てもいい : on peut ; avec か ou ？, on demande si l'on peut. 〜なくてもいい : on n'est pas obligé.",
        "〜てもいい: one may; with か or ？, one asks whether one may. 〜なくてもいい: one does not have to.",
        "帰ってもいい。", "Tu peux rentrer.", "You may go home.",
    ),
    ADVICE(
        "Conseil", "Advice",
        "〜ほうがいい, 〜ばいい, 〜たらいい : quelque chose « est bien » (いい).",
        "〜ほうがいい, 〜ばいい, 〜たらいい: something \"is good\" (いい).",
        "医者に行ったほうがいい。", "Tu devrais voir un médecin.", "You should see a doctor.",
    ),
    EXCLAMATION(
        "Exclamation", "Exclamation",
        "なんて ou なんと en tête, puis 〜んだ ou 〜だろう à la fin : « que c'est… ! ».",
        "なんて or なんと first, then 〜んだ or 〜だろう at the end: \"how…!\".",
        "なんて寒いんだ！", "Qu'est-ce qu'il fait froid !", "How cold it is!",
    ),
    HEARSAY(
        "Ouï-dire", "Hearsay",
        "〜そうだ après une forme complète (来るそうだ), ou 〜って／〜だって en fin de phrase : on répète ce qu'on a entendu.",
        "〜そうだ after a full form (来るそうだ), or 〜って／〜だって at the end: repeating what one heard.",
        "明日は雨だって。", "Il paraît qu'il pleuvra demain.", "I hear it'll rain tomorrow.",
    ),
    SUPPOSITION(
        "Supposition", "Supposition",
        "La fin nuance le degré de certitude : 〜かも (peut-être), 〜だろう (sans doute), 〜はず (normalement), 〜に違いない (sûrement) ; 〜そうだ, 〜ようだ, 〜みたい, 〜らしい : on dirait. 〜だろ ou 〜でしょ peut aussi quêter l'accord : « hein ? ».",
        "The ending tells how certain it is: 〜かも (maybe), 〜だろう (probably), 〜はず (should), 〜に違いない (surely); 〜そうだ, 〜ようだ, 〜みたい, 〜らしい: it seems. 〜だろ or 〜でしょ may also seek agreement: \"right?\".",
        "彼は来ないかもしれない。", "Il ne viendra peut-être pas.", "He might not come.",
    ),
    QUESTION(
        "Question", "Question",
        "か ou の à la fin, un ？, ou un mot interrogatif (何, 誰, どこ, なぜ…). L'ordre des mots ne change pas.",
        "か or の at the end, a ？, or a question word (何, 誰, どこ, なぜ…). Word order does not change.",
        "どこへ行くの？", "Où vas-tu ?", "Where are you going?",
    ),
    EXPLANATION(
        "Explication, insistance", "Explanation, emphasis",
        "La phrase finit par 〜んだ／〜のだ : on explique la situation ou on insiste (« c'est que… »). Après un verbe au présent, sur un ton ferme, cela peut être un ordre.",
        "The sentence ends with 〜んだ／〜のだ: explaining the situation or insisting (\"it's that…\"). After a verb in the present, in a firm tone, it may be an order.",
        "頭が痛いんだ。", "C'est que j'ai mal à la tête.", "It's that I have a headache.",
    ),
    CONDITION(
        "Condition", "Condition",
        "La première partie finit par 〜ば, 〜たら, 〜なら ou 〜と ; la suite dit ce qui en découle. もし l'annonce parfois.",
        "The first part ends with 〜ば, 〜たら, 〜なら or 〜と; what follows is the result. もし sometimes announces it.",
        "雨が降ったら帰る。", "S'il pleut, je rentre.", "If it rains, I'll go home.",
    ),
    CONCESSION(
        "Opposition, concession", "Contrast, concession",
        "〜ても (même si), 〜のに, 〜くせに (alors que) : la suite contredit ce qu'on attendait. En fin de phrase, 〜のに laisse un regret ou un reproche en suspens.",
        "〜ても (even if), 〜のに, 〜くせに (although): what follows goes against expectations. At the end of a sentence, 〜のに leaves a regret or reproach hanging.",
        "呼んでも来ない。", "On a beau l'appeler, il ne vient pas.", "Even if you call, he doesn't come.",
    ),
    CAUSE(
        "Cause", "Cause",
        "La raison vient d'abord, marquée par 〜から, 〜ので, 〜せいで ou 〜おかげで : l'inverse de « parce que ».",
        "The reason comes first, marked by 〜から, 〜ので, 〜せいで or 〜おかげで: the reverse of \"because\".",
        "寒いから帰ろう。", "Il fait froid, rentrons.", "It's cold, so let's go home.",
    ),
    PURPOSE(
        "But", "Purpose",
        "Verbe au présent + 〜ために, ou radical + に + 行く／来る : ce qui précède est l'objectif.",
        "Verb in the present + 〜ために, or stem + に + 行く／来る: what comes before is the goal.",
        "本を買いに行く。", "Je vais acheter un livre.", "I'm going to buy a book.",
    ),
    QUOTE(
        "Citation", "Quotation",
        "と ou って ferme les paroles ou la pensée citées, juste avant 言う, 思う, 聞く… Tout ce qui précède peut être cité.",
        "と or って closes the quoted words or thought, just before 言う, 思う, 聞く… Everything before it may be quoted.",
        "彼は行くと言った。", "Il a dit qu'il irait.", "He said he would go.",
    ),
    COMPARISON(
        "Comparaison", "Comparison",
        "AよりB : B dépasse A. 〜みたいに, 〜のように : à la manière de. 〜ば〜ほど : plus… plus…",
        "AよりB: B exceeds A. 〜みたいに, 〜のように: in the manner of. 〜ば〜ほど: the more… the more…",
        "犬より猫が好きだ。", "Je préfère les chats aux chiens.", "I like cats more than dogs.",
    ),
    PASSIVE(
        "Passif", "Passive",
        "Verbe en 〜れる／〜られる, celui qui agit est marqué par に. Souvent, le sujet subit. Le même 〜られる peut dire « pouvoir » ou marquer le respect.",
        "Verb in 〜れる／〜られる, the one acting is marked by に. The subject often suffers it. The same 〜られる may mean \"can\" or show respect.",
        "犬に手を噛まれた。", "Je me suis fait mordre la main par un chien.", "I got my hand bitten by a dog.",
    ),
    CAUSATIVE(
        "Causatif", "Causative",
        "Verbe en 〜せる／〜させる : faire faire, ou laisser faire. Celui qui agit est marqué par に ou を.",
        "Verb in 〜せる／〜させる: to make or let someone do. The one acting is marked by に or を.",
        "子供に野菜を食べさせる。", "Faire manger des légumes à un enfant.", "To make a child eat vegetables.",
    ),
    ;

    fun title(lang: Lang) = if (lang == Lang.FR) fr else en
    fun clue(lang: Lang) = if (lang == Lang.FR) clueFr else clueEn
    fun translation(lang: Lang) = if (lang == Lang.FR) exampleFr else exampleEn
}

/**
 * Type reconnu, et les morceaux qui le signalent ([clues], dans l'ordre de la phrase).
 * [sure] est faux si la même forme peut dire autre chose : l'interface doit alors le dire.
 */
data class SentenceMatch(val type: SentenceType, val clues: List<IntRange>, val sure: Boolean = true)

/**
 * Types des phrases d'une bulle, d'après les tournures déjà repérées et la place qu'elles occupent :
 * l'intention (question, ordre, souhait…) se lit à la fin, une seule par phrase ; les liens (condition,
 * cause, citation…) se lisent n'importe où. Une phrase sans marque nette n'a pas de type : mieux vaut
 * se taire que tromper.
 */
object Sentences {
    private val INTERROGATIVES = setOf(
        "何", "なに", "なん", "誰", "だれ", "どこ", "いつ", "なぜ", "何故", "どう", "どうして", "どんな", "どの", "どういう", "どうやって", "どっち", "どちら", "どれ", "いくら", "いくつ",
    )

    /** Formes sans équivoque, reconnues même avant une virgule (黙れ、バカ). */
    private val STRONG = setOf("imperative", "nasai", "na-prohibition", "tekure", "tekudasai", "okudasai", "na-order")

    fun detect(tokens: List<Token>, grammar: List<GrammarMatch>): List<SentenceMatch> {
        val found = mutableListOf<SentenceMatch>()
        var start = 0
        while (start < tokens.size) {
            var stop = start
            while (stop < tokens.size && !tokens[stop].closes()) stop++
            while (stop < tokens.size && tokens[stop].closes()) stop++
            val inside = grammar.filter { it.first >= start && it.last < stop }
            Sentence(tokens, start, stop, inside).run {
                intention()?.let { found += it }
                found += links()
            }
            start = stop
        }
        // Un type par bulle suffit, avec tous ses indices
        return found.groupBy { it.type }.map { (type, m) -> SentenceMatch(type, m.flatMap { it.clues }.distinct().sortedBy { it.first }, m.any { it.sure }) }
    }

    private fun Token.isSymbol() = pos1 == "記号" || surface.none { it.isLetterOrDigit() && it !in "ーッっ" }
    private fun Token.closes() = isSymbol() && surface.any { it in "。．！？!?\n" }

    /** Phrase : morceaux [start] à [stop] exclu, ponctuation finale comprise. */
    private class Sentence(val t: List<Token>, val start: Int, val stop: Int, val grammar: List<GrammarMatch>) {
        val asks = (start until stop).any { t[it].closes() && t[it].surface.any { c -> c in "？?" } }
        val trailsOff = (start until stop).lastOrNull { !t[it].isSymbol() }?.let { last -> (last + 1 until stop).any { t[it].surface.any { c -> c in "…‥、・" } } } == true
        val last = (start until stop).lastOrNull { !t[it].isSymbol() } ?: -1

        /** 誰か, 何も, 何が何でも, 何があっても ne posent pas de question ; なんだ、 en tête est une interjection. */
        val question = (start until stop).firstOrNull { i ->
            t[i].surface in INTERROGATIVES && t[i].pos1 != "感動詞" && !(t[i].surface == "なん" && t.getOrNull(i + 2)?.pos2 == "読点") &&
                (i until stop).none { t[it].surface in INTERROGATIVES && t.getOrNull(it + 1)?.surface in setOf("か", "も", "でも", "だって", "とも") } &&
                grammar.none { it.point.id == "temo" && it.first > i }
        }

        /** Peut suivre la marque d'une intention sans la changer : particules finales, copule, passé, んだ. */
        private fun closing(i: Int) = t[i].isSymbol() || t[i].pos2 == "終助詞" || t[i].surface == "か" || t[i].surface == "のに" || t[i].surface in setOf("ん", "の") && t[i].pos1 == "名詞" ||
            t[i].pos1 == "助動詞" && t[i].baseForm.let { if (it == "*") t[i].surface else it } in setOf("だ", "です", "た", "ます", "う", "っす")

        private fun final(m: GrammarMatch): Boolean {
            val end = if (m.point.id in STRONG) (m.last + 1 until stop).firstOrNull { t[it].pos2 == "読点" } ?: stop else stop
            return (m.last + 1 until end).all(::closing)
        }

        private fun atEnd(vararg ids: String) = grammar.lastOrNull { it.point.id in ids && final(it) }
        private fun GrammarMatch.of(type: SentenceType, sure: Boolean = true) = SentenceMatch(type, listOf(first..last), sure)

        fun intention(): SentenceMatch? {
            if (last < start) return null
            atEnd("na-prohibition", "tewaikenai")?.let { return it.of(SentenceType.PROHIBITION, !asks) }
            // Suivi de ください ou くれ, c'est bien une défense ; seul, 〜ないで peut aussi vouloir dire « sans »
            grammar.lastOrNull { it.point.id == "naide" }?.let { n ->
                val then = grammar.firstOrNull { it.point.id in setOf("tekudasai", "tekure") && it.first <= n.last + 1 && it.last > n.last && final(it) }
                if (then != null) return SentenceMatch(SentenceType.PROHIBITION, listOf(n.first..then.last))
                if (final(n) && !trailsOff) return n.of(SentenceType.PROHIBITION, sure = false)
            }
            atEnd("njanai")?.let { return it.of(SentenceType.PROHIBITION, sure = false) }
            atEnd("imperative", "nasai", "na-order")?.let { return it.of(SentenceType.ORDER) }
            atEnd("tekure", "tekudasai", "okudasai")?.let { return it.of(SentenceType.REQUEST) }
            favour()?.let { return it }
            invitation()?.let { return it }
            exclamation()?.let { return it }
            atEnd("you-ni-wish")?.let { return it.of(SentenceType.WISH) }
            atEnd("ba-yokatta")?.let { return it.of(SentenceType.REGRET) }
            atEnd("datte-end", "sou-hearsay")?.let { return it.of(SentenceType.HEARSAY) }
            atEnd("darou")?.takeIf { question == null }?.let { return it.of(SentenceType.SUPPOSITION, sure = t[it.last].surface == "う" && !asks) }
            // 座ってもいいですか : on demande la permission
            if (question == null) atEnd("temoii", "nakute-ii")?.let { return it.of(SentenceType.PERMISSION) }
            question()?.let { return it }
            atEnd("tte")?.let { return it.of(SentenceType.HEARSAY, sure = false) }
            atEnd("tai", "tehoshii")?.let { return it.of(SentenceType.WISH) }
            // 見たくない : ce qu'on ne veut pas
            grammar.lastOrNull { it.point.id == "tai" && t.getOrNull(it.last + 1)?.baseForm == "ない" && (it.last + 2 until stop).all(::closing) }
                ?.let { return SentenceMatch(SentenceType.WISH, listOf(it.first..it.last + 1)) }
            atEnd("nakereba", "beki")?.let { return it.of(SentenceType.OBLIGATION) }
            atEnd("hou-ga-ii", "ba-ii")?.let { return it.of(SentenceType.ADVICE) }
            atEnd("kamoshirenai", "ni-chigainai", "ni-kimatteru", "hazu", "rashii", "sou-looks", "mitai", "you")?.takeIf { it.point.id != "you" || t.getOrNull(it.first - 1)?.surface != "の" }?.let { return it.of(SentenceType.SUPPOSITION) }
            atEnd("noda")?.let { return it.of(SentenceType.EXPLANATION) }
            return bareTe()
        }

        /** てくれない？, てもらえますか : un service demandé sous forme de question. */
        private fun favour(): SentenceMatch? {
            val m = grammar.lastOrNull { it.point.id == "tekureru" } ?: return null
            val verb = t[m.last].baseForm
            val rest = (m.last + 1..last).map { t[it] }
            val negative = rest.any { it.baseForm in setOf("ない", "ん") || it.surface in setOf("ない", "ん", "ねえ") }
            val allowed = rest.all { it.pos1 == "助動詞" && it.surface != "た" || it.surface == "か" || it.pos2 == "終助詞" }
            val requests = verb in setOf("くれる", "もらえる", "いただける") && (asks || t[last].surface == "か") && question == null
            return if (requests && allowed && (negative || verb != "くれる" || asks)) SentenceMatch(SentenceType.REQUEST, listOf(m.first..last), sure = negative || verb != "くれる") else null
        }

        private fun invitation(): SentenceMatch? {
            atEnd("volitional")?.takeIf { question == null }?.let { return it.of(SentenceType.INVITATION) }
            if (question != null) return null
            // 行きませんか, 行かない？ : le verbe suivi directement de la négation, au présent
            val ka = if (t[last].surface == "か") last - 1 else last
            val neg = t.getOrNull(ka) ?: return null
            val polite = ka - 1 >= start && neg.surface == "ん" && t[ka - 1].surface == "ませ" && ka < last
            val casual = neg.surface == "ない" && neg.pos1 == "助動詞" && asks
            val verb = t.getOrNull(if (polite) ka - 2 else ka - 1)?.takeIf { it.pos1 == "動詞" && it.pos2 == "自立" } ?: return null
            // Un état ne se propose pas : ありませんか, 分からない？ sont de vraies questions
            if (verb.baseForm in setOf("ある", "いる", "分かる", "わかる", "知る", "できる", "見える", "聞こえる", "違う", "すむ", "なる") || !polite && !casual) return null
            val together = (start until ka).any { t[it].surface == "一緒" || t[it].surface == "いっしょ" }
            return SentenceMatch(SentenceType.INVITATION, listOf((if (polite) ka - 1 else ka)..last), sure = together)
        }

        private fun exclamation(): SentenceMatch? {
            val nante = (start until last).firstOrNull { t[it].surface in setOf("なんて", "何て", "なんと") } ?: return null
            // En tête de phrase : après un nom, なんて rabaisse (お前なんて)
            if (nante != start || asks) return null
            // なんて言うんだ demande « comment » : il faut un adjectif, pas un verbe
            if ((nante + 1..last).any { t[it].pos1 == "動詞" }) return null
            return atEnd("noda", "darou")?.let { SentenceMatch(SentenceType.EXCLAMATION, listOf(nante..nante, it.first..it.last)) }
        }

        private fun question(): SentenceMatch? {
            // いいじゃないか, かな : une remarque plus qu'une question
            if (!asks && atEnd("janaika") != null) return null
            // やめないか, 行かないか : ordre, invitation ou question, le ton seul le dit. たまるか : « pas question ! »
            if (!asks && question == null && t[last].surface == "か" && last > start && (t[last - 1].surface == "ない" || t[last - 1].baseForm == "たまる")) return null
            val clues = mutableListOf<IntRange>()
            question?.let { clues += it..it }
            val particle = t[last].surface == "か" || t[last].surface == "の" && t[last].pos2 == "終助詞" && (asks || question != null)
            val kana = atEnd("kana")
            if (kana != null) clues += kana.first..kana.last else if (particle) clues += last..last
            if (asks) clues += (last + 1 until stop).first { i -> t[i].surface.any { it in "？?" } }.let { it..it }
            if (clues.isEmpty()) return null
            val copula = question != null && (atEnd("noda") != null || t[last].surface in setOf("だ", "です", "だよ", "よ"))
            // Un か sans ？ peut marquer la prise de conscience (そうか) ; un mot interrogatif seul, une question indirecte
            val sure = asks || particle && (question != null || t[last - 1].surface in setOf("ます", "です", "まし")) || copula
            // Le mot interrogatif dans une question rapportée (何を考えているか分からない) n'interroge pas ; à la fin, si
            if (!asks && !particle && !copula && kana == null && (last - clues.first().first > 2 || (start..last).any { t[it].surface == "か" })) return null
            return SentenceMatch(SentenceType.QUESTION, clues, sure)
        }

        /** 助けて！ : て en fin de phrase, sans suite. Souvent une demande, parfois une phrase inachevée. */
        private fun bareTe(): SentenceMatch? {
            val end = (last downTo start).firstOrNull { t[it].pos2 != "終助詞" } ?: return null
            val verb = t.getOrNull(end - 1) ?: return null
            // 疲れてて… décrit ; 待っててね demande
            if (t[end].surface == "て" && t[end].baseForm == "てる" && t.getOrNull(end + 1)?.surface in setOf("ね", "よ")) {
                return SentenceMatch(SentenceType.REQUEST, listOf(end - 1..end), sure = false)
            }
            val te = t[end].surface in setOf("て", "で") && t[end].pos2 == "接続助詞"
            val action = verb.pos1 == "動詞" && verb.baseForm !in setOf("ある", "いる", "てる", "ちゃう", "れる", "られる", "できる", "なる")
            return if (te && action && end > start && !trailsOff && question == null) SentenceMatch(SentenceType.REQUEST, listOf(end..end), sure = false) else null
        }

        fun links(): List<SentenceMatch> {
            val out = mutableListOf<SentenceMatch>()
            for (m in grammar) {
                // Une condition ou une cause relie deux propositions, sauf si la suite est sous-entendue
                val open = (m.last + 1..last).any { !closing(it) }
                when (m.point.id) {
                    "ba", "tara", "nara", "to-cond" -> if (open && grammar.none { it.point.id == "ba-hodo" && it.first == m.first }) out += m.of(SentenceType.CONDITION, sure = m.point.id != "tara")
                    "temo", "noni", "noni-na", "kuseni" -> out += m.of(SentenceType.CONCESSION)
                    "kara-because", "node", "sei", "okage" -> out += m.of(SentenceType.CAUSE)
                    "tame" -> if (t.getOrNull(m.first - 1)?.let { it.pos1 == "動詞" && it.conjForm == "基本形" } == true) out += m.of(SentenceType.PURPOSE, sure = false)
                    "ni-iku" -> out += m.of(SentenceType.PURPOSE)
                    "to-quote", "youtoomou" -> out += m.of(SentenceType.QUOTE)
                    "tte" -> if (open) out += m.of(SentenceType.QUOTE, sure = false)
                    "yori", "ba-hodo" -> out += m.of(SentenceType.COMPARISON)
                    "mitai", "you" -> if (t.getOrNull(m.first - 1)?.surface == "の" && !open) out += m.of(SentenceType.COMPARISON, sure = (start until m.first).any { t[it].surface == "まるで" }) else if (open && t.getOrNull(m.last + 1)?.surface == "に" && t.getOrNull(m.first - 1)?.pos1 != "動詞" && t.getOrNull(m.first - 1)?.pos1 != "助動詞") out += m.of(SentenceType.COMPARISON)
                    // 来られる n'est guère un passif ; après une personne qu'on respecte, 〜れる peut être une politesse
                    "reru" -> if (t.getOrNull(m.first - 1)?.baseForm != "来る") {
                        val polite = (start until stop).any { t[it].surface in setOf("先生", "様", "さん", "殿", "社長", "ます", "まし") }
                        out += m.of(SentenceType.PASSIVE, sure = agent(m.first) != null || !polite)
                    }
                    // 食べられる veut souvent dire « pouvoir » : il faut quelqu'un qui agit
                    "rareru" -> if (t.getOrNull(m.first - 1)?.baseForm != "来る") agent(m.first)?.let { out += SentenceMatch(SentenceType.PASSIVE, listOf(it..it, m.first..m.last), sure = false) }
                    "saseru" -> out += m.of(SentenceType.CAUSATIVE)
                    "saserareru" -> out += listOf(m.of(SentenceType.CAUSATIVE), m.of(SentenceType.PASSIVE))
                }
            }
            return out
        }

        /** Le に de celui qui agit, juste après une personne ou un être. */
        private fun agent(before: Int) = (start + 1 until before).lastOrNull {
            t[it].surface == "に" && t[it].pos2 == "格助詞" && (t[it - 1].pos2 == "代名詞" && t[it - 1].surface !in setOf("ここ", "そこ", "あそこ", "どこ") || t[it - 1].pos3 == "人名" || t[it - 1].surface in BEINGS)
        }
    }

    private val BEINGS = setOf("先生", "母", "父", "親", "人", "男", "女", "子供", "子", "友達", "犬", "猫", "奴", "敵", "警察", "医者", "兄", "姉", "弟", "妹", "さん", "君", "達", "たち", "みんな")
}
