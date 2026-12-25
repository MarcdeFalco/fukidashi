package dev.marc.japanesehelper.core.text

/**
 * Un point de grammaire. Les textes ici sont en français ; l'anglais est dans GrammarEn.kt.
 * [level] : niveau JLPT indicatif. [example] : « phrase japonaise + espace + traduction ».
 * Utiliser [text] pour l'affichage.
 */
data class GrammarPoint(
    val id: String,
    val pattern: String,
    val title: String,
    val level: String,
    val explanation: String,
    val example: String? = null,
) {
    /** Construction, en abrégé : « V-て + しまう » (voir GrammarForms.kt). */
    fun form(lang: Lang): String? = GRAMMAR_FORMS[id]?.let { if (lang == Lang.FR) it else it.replace("radical", "stem").replace("phrase", "sentence").replace("qui agit", "who acts").replace("qui en profite", "who benefits") }
}

/** Textes d'un point de grammaire dans une langue donnée. */
data class GrammarPointText(
    val pattern: String,
    val title: String,
    val explanation: String,
    val exampleJa: String?,
    val exampleTranslation: String?,
)

fun GrammarPoint.text(lang: Lang): GrammarPointText {
    val ja = example?.substringBefore(' ')
    return when (lang) {
        Lang.FR -> GrammarPointText(pattern, title, explanation, ja, example?.substringAfter(' ', ""))
        Lang.EN -> GRAMMAR_EN.getValue(id).let { GrammarPointText(it.pattern ?: pattern, it.title, it.explanation, ja, it.example) }
    }
}

/** Point de grammaire repéré sur les morceaux [first]..[last] de la phrase. */
data class GrammarMatch(val point: GrammarPoint, val first: Int, val last: Int)

/**
 * Détection des points de grammaire sur les morceaux Kuromoji (IPADIC).
 * Chaque règle regarde à partir d'un morceau et renvoie l'indice du dernier morceau reconnu.
 */
object Grammar {
    private class Rule(val point: GrammarPoint, val match: (List<Token>, Int) -> Int?)

    private val rules = mutableListOf<Rule>()

    private fun rule(
        id: String, pattern: String, title: String, level: String, explanation: String, example: String? = null,
        match: (List<Token>, Int) -> Int?,
    ) {
        rules += Rule(GrammarPoint(id, pattern, title, level, explanation, example), match)
    }

    val points: List<GrammarPoint> get() = rules.map { it.point }

    fun detect(tokens: List<Token>): List<GrammarMatch> {
        val found = linkedMapOf<Triple<String, Int, Int>, GrammarMatch>()
        for (i in tokens.indices) for (r in rules) {
            val end = r.match(tokens, i) ?: continue
            found.getOrPut(Triple(r.point.id, i, end)) { GrammarMatch(r.point, i, end) }
        }
        // Les morceaux d'une tournure ne comptent plus à part : dans なければならない, ni condition ni négation
        val kept = found.values.filter { m ->
            // やってみろ : l'ordre s'ajoute à 〜てみる
            m.point.id == "imperative" ||
            found.values.none { o -> o !== m && o.point.id !in OPEN && o.first <= m.first && o.last >= m.last &&
                (o.last - o.first > m.last - m.first || o.point.id == "nakereba" && m.point.id in setOf("nai", "ba")) }
        }
        // Dans l'ordre de la phrase, les tournures longues avant leurs parties
        return kept.sortedWith(compareBy({ it.first }, { -(it.last - it.first) }))
    }

    /** Tournures qui contiennent des mots sans les expliquer (しか〜ない, 〜ば〜ほど, お待ちください). */
    internal val OPEN = setOf("shika", "ba-hodo", "okudasai", "ni-iku", "naru")

    // --- Outils de reconnaissance ---

    private fun List<Token>.at(i: Int) = getOrNull(i)
    private fun Token?.particle(vararg base: String, pos2: String? = null) =
        this != null && pos1 == "助詞" && baseForm in base && (pos2 == null || this.pos2.startsWith(pos2))
    private fun Token?.aux(vararg base: String) = this != null && pos1 == "助動詞" && baseForm in base
    private fun Token?.subVerb(vararg base: String) = this != null && pos1 == "動詞" && pos2 == "非自立" && baseForm in base
    private fun Token?.te() = particle("て", "で", pos2 = "接続助詞")
    /** Fin de proposition. Kuromoji classe parfois « !? » parmi les noms : on regarde les caractères. */
    private fun Token?.isEnd() = this == null || pos1 == "記号" || surface.none { it.isLetterOrDigit() && it !in "ーッっ" }
    private fun Token?.noun(vararg s: String) = this != null && pos1 == "名詞" && surface in s

    /** ない sous toutes ses formes, ねえ compris (parfois pris pour la particule ね par Kuromoji). */
    private fun Token?.neg() = this != null && (pos1 in setOf("助動詞", "形容詞") && baseForm in setOf("ない", "無い", "ぬ", "ん") || surface == "ねえ" || surface == "ねぇ")

    /** Négation, polie ou non : la longueur en morceaux de ない (1) ou ません (2), 0 sinon. */
    private fun List<Token>.negLength(i: Int) = when {
        at(i).neg() -> 1
        at(i).aux("ます") && at(i + 1).neg() -> 2
        else -> 0
    }

    /** と de citation : un verbe de parole ou de pensée suit ; juste après, si と suit un nom (先生と話した n'en est pas une). */
    private fun List<Token>.quotes(i: Int): Boolean {
        if (!at(i).particle("と") || at(i - 1) == null) return false
        if (at(i - 1)?.pos1 in setOf("名詞", "副詞")) return at(i + 1)?.baseForm in NAMING
        return (i + 1..i + 6).takeWhile { at(it) != null && !at(it).isEnd() }.any { at(it)?.baseForm in SAYING }
    }

    private val NAMING = setOf("言う", "いう", "呼ぶ", "思う", "書く", "名乗る", "申す", "考える")
    private val SAYING = NAMING + setOf(
        "聞く", "聞こえる", "信じる", "決める", "叫ぶ", "答える", "伝える", "約束", "感じる", "分かる", "わかる", "知る", "頼む", "誓う", "怒鳴る",
        "つぶやく", "述べる", "思える", "言える", "疑う", "願う", "認める", "おもう", "祈る", "話す", "思い出す", "気づく",
    )

    private fun Token?.good() = this != null && pos1 == "形容詞" && baseForm in setOf("いい", "よい", "良い")
    private fun Token?.bad() = this != null && baseForm in setOf("だめ", "駄目", "ダメ")

    private val PLACES = setOf("ここ", "そこ", "あそこ", "どこ", "こっち", "そっち", "あっち", "どっち", "こちら", "そちら", "あちら", "どちら", "これ", "それ", "あれ", "どれ", "何", "なに", "なん")

    /** Mots qui désignent une personne ou un animal, seuls ou en fin de nom composé. */
    private val BEINGS = setOf(
        "先生", "母", "父", "親", "両親", "人", "男", "女", "子供", "子ども", "子", "友達", "友だち", "犬", "猫", "奴", "敵", "警察", "医者", "兄", "姉", "弟", "妹",
        "夫", "妻", "息子", "娘", "赤ちゃん", "祖父", "祖母", "お母さん", "お父さん", "お兄さん", "お姉さん", "お兄ちゃん", "お姉ちゃん", "おばさん", "おじさん",
        "おばあちゃん", "おじいちゃん", "ママ", "パパ", "さん", "君", "くん", "ちゃん", "様", "達", "たち", "みんな", "家族", "店員", "警官", "社長", "部長", "先輩", "後輩",
        "仲間", "王", "神", "鬼", "悪魔", "誰", "だれ", "やつ", "者", "ばあちゃん", "じいちゃん", "母さん", "父さん", "兄さん", "姉さん", "兄ちゃん", "姉ちゃん",
    )

    private fun Token.being() = isName || pos3 == "人名" || surface in BEINGS || pos1 == "名詞" && baseForm.endsWith("ちゃん") ||
        pos1 == "名詞" && baseForm.endsWith("さん") && pos2 == "一般" || pos2 == "代名詞" && surface !in PLACES

    /** Verbes dont le に garde son sens ordinaire (lieu, but, personne visée), quelle que soit la suite. */
    private val AIMING = setOf("会う", "あう", "勝つ", "負ける", "任せる", "似る", "頼む", "近づく", "触る", "触れる", "謝る", "従う", "抱きつく", "付き合う", "なる")
    private val MOVING = setOf(
        "行く", "いく", "来る", "くる", "帰る", "入る", "出る", "乗る", "のる", "着く", "座る", "住む", "置く", "書く", "貼る", "入れる", "載せる", "乗せる", "のせる",
        "連れる", "送る", "戻る", "登る", "泊まる", "集まる", "呼ぶ", "上がる", "落ちる", "隠す", "しまう", "運ぶ", "並べる", "埋める",
    )
    private val RECEIVING = setOf("もらう", "貰う", "いただく", "借りる", "習う", "教わる")

    /**
     * Rôle du に au morceau [i], d'après le verbe dont il dépend : le premier qui suit, ou, pour une personne
     * devant une citation (母に行けと言われた), celui qui la rapporte. Null si ce n'est pas un に de nom.
     */
    private fun List<Token>.niRole(i: Int): String? {
        if (!at(i).particle("に", pos2 = "格助詞")) return null
        val noun = at(i - 1) ?: return "ni"
        val being = noun.being()
        var verb = nextVerb(i + 1) ?: return "ni"
        var end = verbEnd(verb)
        if (being && at(end + 1).particle("と", "って") && plainVoice(verb, end)) {
            nextVerb(end + 2)?.takeIf { it <= end + 3 && at(it)?.baseForm in SAYING }?.let { verb = it; end = verbEnd(it) }
        }
        val after = subList(verb + 1, end + 1)
        val base = this[verb].baseForm
        fun has(vararg b: String) = after.any { it.baseForm in b }
        val causative = after.any { it.pos2 == "接尾" && it.baseForm in setOf("せる", "させる") }
        val passive = after.any { it.pos2 == "接尾" && it.baseForm in setOf("れる", "られる") }
        // 〜られない veut plus souvent dire « ne pas pouvoir »
        val unsure = !causative && has("られる") && after.any { it.neg() }
        val favor = has("もらう", "もらえる", "いただく", "いただける", "ほしい", "欲しい")
        val benefit = has("くれる", "くださる", "あげる", "やる")
        val role = when {
            base in AIMING -> return "ni"
            favor -> "ni-favor"
            causative && passive -> "ni-forcer"
            causative -> "ni-causee"
            unsure -> "ni-either"
            passive -> "ni-agent"
            !being -> return "ni"
            benefit -> "ni-benefit"
            base in RECEIVING -> "ni-source"
            else -> return "ni"
        }
        if (being) return role
        // Lieu, moment, but : 机に置かれた, 誕生日に買ってもらった, 一緒に食べてもらった
        val ordinary = base in MOVING || noun.surface in PLACES || noun.pos2 in setOf("サ変接続", "副詞可能", "形容動詞語幹", "数", "非自立", "接尾") || noun.pos3 == "地域" || noun.pos1 != "名詞"
        return if (ordinary) "ni" else "ni-either"
    }

    /** Premier verbe à partir de [from], dans la même phrase. */
    private fun List<Token>.nextVerb(from: Int): Int? =
        // Les paroles entre guillemets ont leur propre verbe : 先生に「帰れ」と言われた
        generateSequence(from) { i ->
            if (at(i)?.surface in setOf("「", "『")) (i + 1..lastIndex).firstOrNull { this[it].surface.last() in "」』" }?.plus(1) else i + 1
        }.takeWhile { at(it) != null && (!at(it).isEnd() || this[it].pos2 == "読点" || this[it].surface in setOf("「", "『")) }
            .firstOrNull { this[it].pos1 == "動詞" && this[it].pos2 == "自立" }

    /** Dernier morceau du verbe [verb], auxiliaires compris. */
    private fun List<Token>.verbEnd(verb: Int): Int {
        var j = verb
        while (at(j + 1)?.let { it.pos1 == "助動詞" || it.pos1 in setOf("動詞", "形容詞") && it.pos2 in setOf("接尾", "非自立") || it.te() } == true) j++
        return j
    }

    private fun List<Token>.plainVoice(verb: Int, end: Int) = subList(verb + 1, end + 1).none { it.pos1 == "動詞" }

    /** Fin de phrase à partir de [i], particules finales comprises ; une virgule ne finit rien. */
    private fun List<Token>.ends(i: Int, comma: Boolean = false): Boolean {
        var j = i
        while (at(j)?.let { it.pos1 == "助詞" && (it.pos2 == "終助詞" || it.surface == "か") } == true) j++
        return at(j).let { it.isEnd() && (comma || it?.pos2 != "読点") }
    }

    /** « Ça ne va pas » après une condition (ならない, いけない, だめ) : indice du dernier morceau. */
    private fun List<Token>.mustNot(i: Int): Int? = when {
        at(i).bad() -> i
        at(i)?.baseForm in setOf("なる", "いける", "行ける") && negLength(i + 1) > 0 -> i + negLength(i + 1)
        else -> null
    }

    /** Verbes d'état : suivis de な, c'est une remarque (« tiens, il y a… »), pas une interdiction. */
    private val STATIVE = setOf("ある", "いる", "できる", "出来る", "見える", "聞こえる", "分かる", "わかる", "違う", "ちがう", "似る", "てる", "言える", "思える")

    /** Potentiels sûrs. Beaucoup de verbes en -eru ont la même forme sans l'être (続ける, 開ける). */
    private val POTENTIAL = setOf(
        "話せる", "会える", "言える", "行ける", "書ける", "読める", "聞ける", "飲める", "歩ける", "泳げる", "使える", "買える", "勝てる", "帰れる",
        "待てる", "死ねる", "戦える", "作れる", "乗れる", "座れる", "走れる", "動ける", "眠れる", "許せる", "払える", "守れる", "救える", "倒せる",
        "殺せる", "消せる", "出せる", "返せる", "やれる", "直せる", "治せる", "洗える", "働ける", "選べる", "飛べる", "遊べる", "休める", "頼める",
    )

    /** Morceau conjugable (verbe, adjectif, auxiliaire) : ce qui peut précéder て, ば… */
    private fun Token?.conjugable() = this != null && pos1 in setOf("動詞", "形容詞", "助動詞")

    /** Fin de la forme en て + verbe auxiliaire [base] (〜ている, 〜てしまう…). */
    private fun teForm(t: List<Token>, i: Int, vararg base: String): Int? =
        if (t.at(i).te() && t.at(i - 1).conjugable() && t.at(i + 1).subVerb(*base)) i + 1 else null

    init {
        // ---------------- Particules ----------------
        rule("wa", "〜は", "Thème", "N5",
            "Marque le thème de la phrase : ce dont on parle (« quant à… »). Se prononce « wa ». " +
                "Il peut aussi marquer un contraste.",
            "私は学生です。 Moi, je suis étudiant.") { t, i -> i.takeIf { t[i].particle("は", pos2 = "係助詞") } }
        rule("ga-subject", "〜が", "Sujet", "N5",
            "Marque le sujet grammatical, souvent une information nouvelle ou mise en valeur.",
            "雨が降る。 La pluie tombe.") { t, i -> i.takeIf { t[i].particle("が", pos2 = "格助詞") } }
        rule("ga-but", "〜が、", "Mais", "N4",
            "Relie deux propositions en opposition (« …, mais… »), style assez soutenu.",
            "高いが、おいしい。 C'est cher, mais bon.") { t, i -> i.takeIf { t[i].particle("が", pos2 = "接続助詞") } }
        rule("wo", "〜を", "Complément d'objet direct", "N5",
            "Marque ce sur quoi porte l'action. Aussi le lieu que l'on traverse ou quitte.",
            "本を読む。 Lire un livre.") { t, i -> i.takeIf { t[i].particle("を") } }
        rule("ni", "〜に", "Destination, lieu, temps, destinataire", "N5",
            "Point d'arrivée : lieu où l'on va ou où quelque chose se trouve, moment précis, " +
                "personne à qui l'on donne ou parle, but.",
            "駅に行く。 Aller à la gare.") { t, i -> i.takeIf { t.niRole(i) == "ni" } }
        rule("ni-agent", "〜に", "Celui qui agit (« par »)", "N4",
            "Avec un verbe au passif, に marque celui qui fait l'action, et non celui vers qui elle va.",
            "犬に噛まれた。 Je me suis fait mordre par un chien.") { t, i -> i.takeIf { t.niRole(i) == "ni-agent" } }
        rule("ni-favor", "〜に", "Celui qui agit (à ma demande ou pour moi)", "N4",
            "Avec 〜てもらう, 〜ていただく ou 〜てほしい, に marque celui qui fait l'action : 父に買ってもらう, c'est le père qui achète.",
            "父に買ってもらった。 Mon père me l'a acheté.") { t, i -> i.takeIf { t.niRole(i) == "ni-favor" } }
        rule("ni-causee", "〜に", "Celui à qui on le fait faire", "N4",
            "Avec 〜せる／〜させる, に marque celui qui fait l'action parce qu'on l'y pousse ou qu'on le laisse faire.",
            "子供に薬を飲ませる。 Faire prendre un médicament à un enfant.") { t, i -> i.takeIf { t.niRole(i) == "ni-causee" } }
        rule("ni-forcer", "〜に", "Celui qui oblige", "N3",
            "Avec 〜せられる／〜させられる, に marque celui qui force ; c'est le sujet, souvent « moi », qui fait l'action.",
            "母に行かせられた。 Ma mère m'a obligé à y aller.") { t, i -> i.takeIf { t.niRole(i) == "ni-forcer" } }
        rule("ni-source", "〜に", "De qui on le reçoit", "N4",
            "Avec もらう, 借りる, 習う, 教わる, に marque celui qui donne, prête ou enseigne (« de », « à »). から est possible aussi.",
            "父にもらった。 Je l'ai reçu de mon père.") { t, i -> i.takeIf { t.niRole(i) == "ni-source" } }
        rule("ni-benefit", "〜に", "À qui, pour qui", "N4",
            "Avec 〜てくれる, 〜てあげる ou 〜てやる, に marque celui qui reçoit ; celui qui agit est marqué par が ou は.",
            "妹に買ってあげた。 Je l'ai acheté pour ma petite sœur.") { t, i -> i.takeIf { t.niRole(i) == "ni-benefit" } }
        rule("ni-either", "〜に", "Celui qui agit, ou bien destination, moment, but", "N4",
            "Avec un passif, un causatif, 〜てもらう ou 〜てほしい, に marque souvent celui qui agit ; il peut aussi garder son sens " +
                "ordinaire. Demandez-vous si le mot devant に peut faire l'action.",
            "大工に直してもらった。 Je l'ai fait réparer par un charpentier.") { t, i -> i.takeIf { t.niRole(i) == "ni-either" } }
        rule("he", "〜へ", "Direction", "N5",
            "Direction d'un déplacement (« vers »). Se prononce « e ».",
            "東へ向かう。 Se diriger vers l'est.") { t, i -> i.takeIf { t[i].particle("へ") } }
        rule("de", "〜で", "Lieu de l'action, moyen, cause", "N5",
            "Lieu où se déroule l'action, moyen ou outil utilisé, cause, ou cadre (« en », « à », « avec »).",
            "電車で行く。 Y aller en train.") { t, i -> i.takeIf { t[i].particle("で", pos2 = "格助詞") } }
        rule("to", "〜と", "Avec, et", "N5",
            "Relie des noms de façon exhaustive (« et ») ou indique avec qui l'on fait quelque chose.",
            "友達と話す。 Parler avec un ami.") { t, i ->
            i.takeIf { t[i].particle("と") && t[i].pos2 != "接続助詞" && t[i].pos3 != "引用" }
        }
        rule("to-quote", "〜と言う／〜と思う", "Citation", "N4",
            "Marque ce qui est dit, pensé ou nommé (« que… »).",
            "行くと言った。 Il a dit qu'il irait.") { t, i -> i.takeIf { t.quotes(i) } }
        rule("to-cond", "〜と", "Condition automatique", "N4",
            "Après un verbe : conséquence naturelle ou habituelle (« quand…, alors… »).",
            "春になると、暖かくなる。 Quand vient le printemps, il fait plus doux.") { t, i ->
            // しないと間に合わない : Kuromoji y voit parfois une citation ; なんだと！ n'a pas de suite
            i.takeIf {
                t[i].particle("と") && !t.ends(i + 1) && !t.quotes(i) && (t[i].pos2 == "接続助詞" || t[i].pos3 == "引用") &&
                    t.at(i - 1).let { p -> p != null && p.pos1 in setOf("動詞", "形容詞", "助動詞") && p.conjForm == "基本形" && p.surface != "う" }
            }
        }
        rule("mo", "〜も", "Aussi, même", "N5",
            "« Aussi » ; avec une négation « non plus » ; après un nombre, insiste sur la quantité.",
            "私も行く。 J'y vais aussi.") { t, i -> i.takeIf { t[i].particle("も") } }
        rule("no", "〜の〜", "Lien entre deux noms", "N5",
            "Relie deux noms : possession ou précision (« de »). Le premier nom qualifie le second.",
            "私の本 Mon livre.") { t, i -> i.takeIf { t[i].particle("の", pos2 = "連体化") } }
        rule("no-nominal", "〜の", "Nominalisation", "N4",
            "Transforme une proposition en nom (« le fait de… », « celui qui… »).",
            "読むのが好き。 J'aime lire.") { t, i ->
            i.takeIf { t[i].pos1 == "名詞" && t[i].pos2 == "非自立" && t[i].surface in setOf("の", "ん") && !t.at(i + 1).aux("だ", "です") }
        }
        rule("noda", "〜のだ／〜んです", "Explication, insistance", "N4",
            "Présente la phrase comme une explication ou une mise en contexte (« c'est que… »).",
            "疲れたんです。 C'est que je suis fatigué.") { t, i ->
            if (t[i].pos1 == "名詞" && t[i].pos2 == "非自立" && t[i].surface in setOf("の", "ん") && t.at(i - 1).let { it.conjugable() || it.te() } && t.at(i + 1).aux("だ", "です")) i + 1 else null
        }
        rule("kara-from", "〜から", "À partir de", "N5",
            "Point de départ dans l'espace ou le temps, ou origine (« de », « depuis »).",
            "東京から来た。 Je viens de Tokyo.") { t, i -> i.takeIf { t[i].particle("から", pos2 = "格助詞") } }
        rule("kara-because", "〜から", "Parce que", "N5",
            "Après une proposition : la cause (« parce que », « comme »), ton assez subjectif.",
            "寒いから、帰る。 Il fait froid, alors je rentre.") { t, i -> i.takeIf { t[i].particle("から", pos2 = "接続助詞") } }
        rule("made", "〜まで", "Jusqu'à", "N5", "Limite dans l'espace ou le temps (« jusqu'à »).",
            "五時まで働く。 Travailler jusqu'à 5 h.") { t, i -> i.takeIf { t[i].particle("まで") } }
        rule("yori", "〜より", "Comparaison", "N4",
            "« Plus que » dans une comparaison (A より B : B plutôt que A) ; à l'écrit, aussi « depuis ».",
            "昨日より暑い。 Il fait plus chaud qu'hier.") { t, i -> i.takeIf { t[i].particle("より") } }
        rule("ya", "〜や〜", "Et (énumération partielle)", "N5",
            "Énumère des exemples sans être exhaustif (« … et …, entre autres »).",
            "本や雑誌 Des livres, des magazines…") { t, i -> i.takeIf { t[i].particle("や", pos2 = "並立助詞") } }
        rule("ka", "〜か", "Question", "N5",
            "En fin de phrase : question. Entre deux noms : « ou ». Après un mot interrogatif : « quelque… ».",
            "行きますか。 Vous y allez ?") { t, i ->
            i.takeIf { t[i].particle("か") && !t.at(i + 1).particle("な", pos2 = "終助詞") }
        }
        rule("kana", "〜かな", "Je me demande si…", "N4",
            "Doute ou question posée à soi-même, ton familier (« je me demande si… », « est-ce que… ? »).",
            "わかるかな。 Est-ce qu'il va comprendre ?") { t, i ->
            if (t[i].particle("か") && t.at(i + 1).particle("な", pos2 = "終助詞")) i + 1 else null
        }
        rule("ne", "〜ね", "N'est-ce pas ?", "N5",
            "En fin de phrase : cherche l'accord ou la connivence (« hein », « n'est-ce pas »).",
            "いい天気ですね。 Il fait beau, hein.") { t, i -> i.takeIf { t[i].particle("ね", pos2 = "終助詞") } }
        rule("yo", "〜よ", "Affirmation", "N5",
            "En fin de phrase : apporte une information nouvelle ou insiste (« tu sais », « je te dis »).",
            "おいしいよ。 C'est bon, tu sais.") { t, i -> i.takeIf { t[i].particle("よ", pos2 = "終助詞") } }
        rule("na-prohibition", "〜な", "Interdiction", "N4",
            "Après un verbe au présent, en fin de phrase : ordre négatif brutal (« ne… pas ! »).",
            "動くな！ Ne bouge pas !") { t, i ->
            val v = t.at(i - 1)
            when {
                // ふざけんな = ふざけるな
                t[i].pos1 == "動詞" && t[i].pos2 == "自立" && t[i].conjForm == "体言接続特殊" && t.at(i + 1).particle("な", pos2 = "終助詞") -> i + 1
                t[i].particle("な", pos2 = "終助詞") && v?.pos1 == "動詞" && v.conjForm == "基本形" && v.baseForm !in STATIVE && t.ends(i + 1, comma = true) -> i
                else -> null
            }
        }
        rule("shika", "〜しか〜ない", "Seulement (avec négation)", "N4",
            "しか + verbe négatif = « ne… que » : insiste sur le peu.",
            "百円しかない。 Je n'ai que 100 yens.") { t, i ->
            if (!t[i].particle("しか")) null
            else (i + 1 until t.size).firstOrNull { t[it].aux("ない", "ぬ", "ん") } ?: i
        }
        rule("dake", "〜だけ", "Seulement", "N5", "Limite (« seulement », « rien que »), sans jugement négatif.",
            "一つだけ Un seul.") { t, i -> i.takeIf { t[i].particle("だけ") } }
        rule("bakari", "〜ばかり", "Rien que, ne faire que", "N3",
            "« Rien que », « ne faire que » ; après た : « venir juste de ».",
            "遊んでばかりいる。 Il ne fait que s'amuser.") { t, i -> i.takeIf { t[i].particle("ばかり") } }
        rule("hodo", "〜ほど", "Au point de, environ", "N3",
            "Degré (« au point de ») ou quantité approximative ; A ほど〜ない : « pas autant que A ».",
            "死ぬほど疲れた。 Fatigué à en mourir.") { t, i -> i.takeIf { t[i].particle("ほど") } }
        rule("kurai", "〜くらい／ぐらい", "Environ, au point de", "N4",
            "Quantité approximative (« environ ») ou degré (« au point de »).",
            "十分ぐらい Environ dix minutes.") { t, i -> i.takeIf { t[i].particle("くらい", "ぐらい") } }
        rule("nado", "〜など", "Et cetera, par exemple", "N4", "Présente des exemples (« entre autres », « par exemple »).",
            "りんごなど Des pommes, entre autres.") { t, i -> i.takeIf { t[i].particle("など") } }
        rule("kedo", "〜けど", "Mais (familier)", "N4",
            "« Mais », « pourtant » ; en fin de phrase, adoucit ou laisse en suspens.",
            "行きたいけど、時間がない。 Je voudrais y aller, mais je n'ai pas le temps.") { t, i ->
            i.takeIf { t[i].particle("けど", "けれど", "けれども") }
        }
        rule("noni", "〜のに", "Alors que, pourtant", "N4",
            "Opposition avec une nuance de surprise, de reproche ou de regret (« alors que… »).",
            "約束したのに来なかった。 Il n'est pas venu alors qu'il avait promis.") { t, i ->
            // Après un passé, Kuromoji coupe parfois en の + に
            i.takeIf { t[i].particle("のに") } ?: if (t[i].noun("の") && t.at(i - 1).aux("た") && t.at(i + 1).particle("に")) i + 1 else null
        }
        rule("node", "〜ので", "Parce que (explication)", "N4",
            "Cause présentée de façon objective et polie (« comme », « étant donné que »).",
            "雨なので、行かない。 Comme il pleut, je n'y vais pas.") { t, i -> i.takeIf { t[i].particle("ので") } }
        rule("nagara", "〜ながら", "Tout en…", "N4",
            "Deux actions simultanées du même sujet (« tout en… ») ; parfois « bien que ».",
            "歩きながら話す。 Parler en marchant.") { t, i -> i.takeIf { t[i].particle("ながら") } }
        rule("tari", "〜たり〜たりする", "Faire des choses comme…", "N4",
            "Énumère des actions à titre d'exemples (« faire entre autres… et… »).",
            "読んだり書いたりする。 Lire, écrire, ce genre de choses.") { t, i -> i.takeIf { t[i].particle("たり", "だり") } }
        rule("shi", "〜し", "Et en plus", "N4", "Accumule des raisons ou des faits (« et puis… », « en plus… »).",
            "安いし、おいしい。 C'est pas cher, et en plus c'est bon.") { t, i ->
            i.takeIf { t[i].particle("し", pos2 = "接続助詞") }
        }
        rule("demo", "〜でも", "Même, … ou autre", "N4",
            "Après un nom : « même » ; propose un exemple parmi d'autres (« un café ou quelque chose »).",
            "子供でもわかる。 Même un enfant comprend.") { t, i -> i.takeIf { t[i].particle("でも") && t.at(i - 1)?.surface !in setOf("なん", "何") } }
        rule("sae", "〜さえ", "Même", "N3", "« Même » (cas extrême) ; さえ〜ば : « il suffit que… ».",
            "名前さえ知らない。 Je ne connais même pas son nom.") { t, i -> i.takeIf { t[i].particle("さえ") } }
        rule("koso", "〜こそ", "Justement, c'est bien…", "N3", "Met fortement en valeur le mot qui précède.",
            "今年こそ Cette année, c'est la bonne.") { t, i -> i.takeIf { t[i].particle("こそ") } }
        rule("tte", "〜って", "Citation familière", "N4",
            "Équivaut à と / という à l'oral : « il paraît que », « (ce qu'on appelle)… ».",
            "明日来るって。 Il dit qu'il vient demain.") { t, i -> i.takeIf { t[i].particle("って") } }
        rule("toka", "〜とか", "Des choses comme", "N4", "Donne des exemples de façon vague, ton familier.",
            "映画とか見る。 Je regarde des films, des trucs comme ça.") { t, i -> i.takeIf { t[i].particle("とか") } }

        // ---------------- Formes verbales et auxiliaires ----------------
        rule("ta", "〜た", "Passé, action accomplie", "N5",
            "Forme passée des verbes, adjectifs et de la copule ; aussi une action achevée.",
            "食べた。 J'ai mangé.") { t, i ->
            // 死んだ : Kuromoji y voit parfois la copule だ
            i.takeIf { t[i].aux("た") && t[i].surface in setOf("た", "だ") || t[i].aux("だ") && t[i].surface == "だ" && t.at(i - 1)?.conjForm == "連用タ接続" }
         }
        rule("nai", "〜ない", "Négation", "N5", "Forme négative (« ne… pas »). Se conjugue comme un adjectif en -i.",
            "わからない。 Je ne comprends pas.") { t, i -> i.takeIf { t[i].aux("ない") } }
        rule("nu", "〜ぬ／〜ん／〜ず", "Négation (littéraire ou familière)", "N3",
            "Ancienne négation : ぬ (écrit, archaïque), ん (oral), ず / ずに (« sans… »).",
            "分からん。 J'en sais rien.") { t, i -> i.takeIf { t[i].aux("ぬ", "ん") } }
        rule("masu", "〜ます", "Forme polie", "N5", "Rend le verbe poli (style neutre-poli, avec des inconnus).",
            "行きます。 J'y vais.") { t, i -> i.takeIf { t[i].aux("ます") } }
        rule("desu", "〜です", "Copule polie", "N5", "« Être » en style poli ; rend aussi un adjectif poli.",
            "学生です。 Je suis étudiant.") { t, i -> i.takeIf { t[i].aux("です") && !t.at(i + 1).aux("う") } }
        rule("da", "〜だ", "Copule", "N5", "« Être » en style neutre (だ, だった, で…).",
            "学生だ。 Je suis étudiant.") { t, i ->
            i.takeIf {
                t[i].aux("だ") && t[i].surface != "だろ" && t.at(i - 1)?.conjForm != "連用タ接続" && !t.at(i + 1).aux("う") && t[i].conjForm != "体言接続" && t[i].conjForm != "仮定形" &&
                    t.at(i - 1)?.pos3 != "助動詞語幹" && !(t[i].surface == "で" && t.at(i + 1).aux("ある"))
            }
        }
        rule("dearu", "〜である", "Copule écrite", "N3",
            "« Être » en style écrit (récits, explications, articles) : である, であった.",
            "藤原氏であった。 C'étaient les Fujiwara.") { t, i ->
            if (t[i].aux("だ") && t[i].surface == "で" && t.at(i + 1).aux("ある")) i + 1 else null
        }
        rule("na-adjective", "〜な＋nom", "Adjectif en -na devant un nom", "N5",
            "な relie un adjectif en -na au nom qu'il qualifie.",
            "静かな部屋 Une pièce calme.") { t, i -> i.takeIf { t[i].aux("だ") && t[i].conjForm == "体言接続" && t.at(i + 1).let { n -> n != null && !n.noun("の", "ん") && n.pos1 != "助詞" } && !t.at(i - 1).noun("よう", "みたい", "そう") } }
        rule("teiru", "〜ている", "Action en cours, état", "N5",
            "Action en train de se faire, habitude, ou état résultant d'une action passée. " +
                "À l'oral, souvent contracté en 〜てる.",
            "備えていた Était doté de (état).") { t, i -> teForm(t, i, "いる") ?: i.takeIf { t[i].subVerb("てる") } }
        rule("teshimau", "〜てしまう／〜ちゃう", "Action achevée (regret)", "N4",
            "Action complètement terminée, souvent involontaire ou regrettée (« finir par », « malheureusement »).",
            "食べてしまった。 J'ai tout mangé (oups).") { t, i -> teForm(t, i, "しまう") ?: i.takeIf { t[i].subVerb("ちゃう", "じゃう", "ちまう") } }
        rule("teoku", "〜ておく", "Faire à l'avance", "N4",
            "Faire quelque chose en prévision, ou laisser dans un état.",
            "買っておく。 L'acheter à l'avance.") { t, i -> teForm(t, i, "おく") ?: i.takeIf { t[i].subVerb("とく", "どく") } }
        rule("temiru", "〜てみる", "Essayer", "N4", "Faire quelque chose pour voir (« essayer de »).",
            "食べてみる。 Goûter pour voir.") { t, i -> teForm(t, i, "みる") }
        rule("tekuru", "〜てくる／〜ていく", "Évolution, direction", "N3",
            "てくる : vers le locuteur ou le présent (« commencer à »). ていく : s'éloigne ou continue dans le futur.",
            "寒くなってきた。 Il commence à faire froid.") { t, i -> teForm(t, i, "くる", "いく") }
        rule("tearu", "〜てある", "État résultant (voulu)", "N4",
            "Quelque chose a été fait (par quelqu'un) et l'état demeure.",
            "窓が開けてある。 La fenêtre a été ouverte (et l'est).") { t, i -> teForm(t, i, "ある") }
        rule("temorau", "〜てもらう", "On le fait pour moi, à ma demande", "N4",
            "« Obtenir que quelqu'un fasse » : le sujet est celui qui reçoit le service, et に marque celui qui agit. " +
                "En français, on retourne la phrase : « X me l'a fait ». 〜ていただく est plus poli.",
            "父に買ってもらった。 Mon père me l'a acheté (j'ai obtenu de lui qu'il l'achète).") { t, i ->
            teForm(t, i, "もらう", "もらえる", "いただく", "いただける")
        }
        rule("sasetemorau", "〜させてもらう", "On me laisse faire", "N3",
            "Causatif + 〜てもらう : je le fais avec l'accord de quelqu'un, marqué par に. Parfois, on m'aide à le faire " +
                "(食べさせてもらう : on me donne à manger). 〜させていただく, très poli, annonce souvent ce qu'on va faire.",
            "先に帰らせてもらった。 On m'a laissé rentrer plus tôt.") { t, i ->
            if (t[i].pos2 == "接尾" && t[i].baseForm in setOf("せる", "させる")) teForm(t, i + 1, "もらう", "もらえる", "いただく", "いただける") else null
        }
        rule("teageru", "〜てあげる", "Le faire pour quelqu'un d'autre", "N4",
            "Le sujet rend le service, à quelqu'un qui n'est pas « moi » ; に marque souvent celui qui en profite.",
            "妹に買ってあげた。 Je l'ai acheté pour ma petite sœur.") { t, i -> teForm(t, i, "あげる") }
        rule("tekureru", "〜てくれる", "Quelqu'un le fait pour moi", "N4",
            "Le sujet (が, は) rend le service, à moi ou à mes proches. Même fait que 〜てもらう, vu du côté de celui qui agit. " +
                "〜てくださる est plus poli.",
            "父が買ってくれた。 Mon père me l'a acheté.") { t, i ->
            teForm(t, i, "くれる", "くださる")
                ?.takeIf { t[it].surface != "ください" && !(t[it].surface == "くれ" && t.ends(it + 1, comma = true)) }
        }
        rule("tekudasai", "〜てください", "Demande polie", "N5", "Demande de faire quelque chose (« s'il vous plaît, … »).",
            "待ってください。 Attendez, s'il vous plaît.") { t, i ->
            teForm(t, i, "くださる")?.takeIf { t[it].surface == "ください" }
        }
        rule("nasai", "〜なさい", "Ordre", "N4", "Ordre donné par quelqu'un qui a autorité (parent, professeur), sans brutalité.",
            "食べなさい。 Mange.") { t, i -> i.takeIf { t[i].surface == "なさい" && t.at(i - 1)?.pos1 == "動詞" } }
        rule("naide", "〜ないで", "Sans faire ; ne fais pas", "N4",
            "Entre deux actions : « sans … ». En fin de phrase : demande de ne pas faire (〜ないでください).",
            "見ないで。 Ne regarde pas.") { t, i ->
            if (t[i].aux("ない") && t.at(i + 1)?.surface == "で" && t.at(i - 1)?.pos1 == "動詞") i + 1 else null
        }
        rule("temoii", "〜てもいい", "Permission", "N4", "« On peut », « ça ne dérange pas si… ».",
            "読んでもいいですか。 Je peux le lire ?") { t, i ->
            val next = if (t.at(i + 1).particle("も")) i + 2 else i + 1
            when {
                !t[i].te() || t.at(i - 1).neg() -> null
                t.at(next).good() -> next
                t.at(next)?.baseForm in setOf("かまう", "構う") && t.negLength(next + 1) > 0 -> next + t.negLength(next + 1)
                else -> null
            }
        }
        rule("tewaikenai", "〜てはいけない", "Interdiction", "N4",
            "« Il ne faut pas », « interdit de ». À l'oral : 〜ちゃいけない / 〜じゃだめ.",
            "ここで吸ってはいけない。 Interdit de fumer ici.") { t, i ->
            when {
                // Après une négation, c'est l'inverse : une obligation (行かなくてはいけない)
                !t.at(i - 1).conjugable() || t.at(i - 1).neg() -> null
                t[i].te() && t.at(i + 1).particle("は") -> t.mustNot(i + 2)
                t[i].particle("ちゃ", "じゃ") -> t.mustNot(i + 1)
                else -> null
            }
        }
        rule("rareru", "〜られる", "Passif, potentiel ou respect", "N4",
            "Selon le contexte : passif (« être … par »), potentiel (« pouvoir »), ou forme de respect. " +
                "Avec une négation, souvent le potentiel ; avec un agent en に, le passif.",
            "見られた Avoir été vu.") { t, i -> i.takeIf { t[i].pos1 == "動詞" && t[i].pos2 == "接尾" && t[i].baseForm == "られる" } }
        rule("reru", "〜れる", "Passif", "N4",
            "Après un verbe godan ou する : passif (« être … par », agent en に). Souvent un désagrément subi. Parfois une forme de respect.",
            "先生に怒られた。 Je me suis fait gronder par le professeur.") { t, i -> i.takeIf { t[i].pos1 == "動詞" && t[i].pos2 == "接尾" && t[i].baseForm == "れる" } }
        rule("saseru", "〜せる／〜させる", "Causatif", "N4", "« Faire faire » ou « laisser faire » quelque chose à quelqu'un.",
            "勉強させる Faire étudier.") { t, i -> i.takeIf { t[i].pos1 == "動詞" && t[i].pos2 == "接尾" && t[i].baseForm in setOf("せる", "させる") } }
        rule("saserareru", "〜させられる", "Causatif-passif", "N3", "« Être obligé de » (on me fait faire).",
            "勉強させられた。 On m'a obligé à étudier.") { t, i ->
            if (t[i].pos2 == "接尾" && t[i].baseForm in setOf("せる", "させる") && t.at(i + 1)?.baseForm in setOf("られる", "れる")) i + 1 else null
        }
        rule("tai", "〜たい", "Désir", "N5", "« Vouloir » faire (pour soi) ; se conjugue comme un adjectif en -i.",
            "行きたい。 Je veux y aller.") { t, i -> i.takeIf { t[i].aux("たい") } }
        rule("darou", "〜だろう／〜でしょう", "Supposition", "N4",
            "Ce que le locuteur croit probable (« sans doute », « j'imagine ») ; sur un ton montant, cherche " +
                "l'approbation (« non ? », « pas vrai ? »).",
            "雨だろう。 Il va sans doute pleuvoir.") { t, i ->
            if (t[i].aux("だ", "です") && t.at(i + 1).aux("う")) i + 1 else i.takeIf { t[i].surface == "だろ" }
        }
        rule("volitional", "〜う／〜よう", "Volitif", "N4", "Proposition (« faisons ») ou intention (« je vais »).",
            "行こう！ Allons-y !") { t, i -> i.takeIf { t[i].aux("う", "よう") && !t.at(i - 1).aux("だ", "です") } }
        rule("youtoomou", "〜ようと思う", "Avoir l'intention de", "N4", "Volitif + と思う : « je pense faire », « j'ai l'intention de ».",
            "行こうと思う。 Je pense y aller.") { t, i ->
            if (t[i].aux("う", "よう") && t.at(i + 1).particle("と") && t.at(i + 2)?.baseForm in setOf("思う", "おもう")) i + 2 else null
        }
        rule("youtosuru", "〜ようとする", "Essayer de, être sur le point de", "N3", "Volitif + とする : l'action est tentée ou va se produire.",
            "逃げようとした。 Il a essayé de s'enfuir.") { t, i ->
            if (t[i].aux("う", "よう") && t.at(i + 1).particle("と") && t.at(i + 2)?.baseForm == "する") i + 2 else null
        }
        rule("ba", "〜ば", "Condition", "N4", "« Si » : la condition entraîne la conséquence.",
            "安ければ買う。 Si c'est pas cher, j'achète.") { t, i -> i.takeIf { t[i].particle("ば", pos2 = "接続助詞") || t[i].conjForm.startsWith("仮定縮約") } }
        rule("nakereba", "〜なければならない／〜なきゃ", "Obligation", "N4",
            "« Il faut », « devoir » (littéralement « si on ne le fait pas, ça ne va pas »). À l'oral, 〜なきゃ, " +
                "〜なくちゃ ou 〜ないと suffisent : la suite est sous-entendue.",
            "行かなければならない。 Je dois y aller.") { t, i ->
            // Dernier morceau de la condition négative : なければ, なきゃ, なくちゃ, なくては, ないと
            val cond = when {
                !t[i].aux("ない") || t.at(i - 1)?.pos1 != "動詞" -> null
                t[i].conjForm.startsWith("仮定縮約") -> i
                t[i].conjForm == "仮定形" && t.at(i + 1).particle("ば") -> i + 1
                t[i].surface == "なく" && t.at(i + 1).particle("ちゃ") -> i + 1
                t[i].surface == "なく" && t.at(i + 1).te() && t.at(i + 2).particle("は") -> i + 2
                t[i].surface == "ない" && t.at(i + 1).particle("と") -> i + 1
                else -> null
            }
            // La suite est souvent sous-entendue : 行かなきゃ。
            cond?.let { t.mustNot(it + 1) ?: it.takeIf { c -> t.ends(c + 1) } }
        }
        rule("tara", "〜たら", "Si, quand", "N4", "Condition ou moment (« si… », « une fois que… », « quand… »).",
            "着いたら電話する。 J'appelle quand j'arrive.") { t, i -> i.takeIf { t[i].aux("た", "だ") && t[i].surface in setOf("たら", "だら") } }
        rule("nara", "〜なら", "Si c'est…", "N4", "Condition sur un sujet évoqué (« si c'est ça… », « quant à… »).",
            "日本語なら話せる。 Le japonais, je le parle.") { t, i -> i.takeIf { t[i].aux("だ") && t[i].surface == "なら" } }
        rule("sou-looks", "〜そう（だ）", "Apparence", "N4",
            "Après un radical de verbe ou d'adjectif : « avoir l'air de », « on dirait que ça va… ».",
            "雨が降りそうだ。 On dirait qu'il va pleuvoir.") { t, i ->
            i.takeIf { t[i].pos1 == "名詞" && t[i].pos3 == "助動詞語幹" && t[i].baseForm == "そう" && t[i].pos2 != "特殊" }
        }
        rule("sou-hearsay", "〜そうだ", "Ouï-dire", "N4", "Après une forme complète : « j'ai entendu dire que », « il paraît que ».",
            "明日は雨だそうだ。 Il paraît qu'il pleuvra demain.") { t, i -> i.takeIf { t[i].aux("そうだ") || t[i].noun("そう") && t[i].pos2 == "特殊" } }
        rule("you", "〜よう（だ／な／に）", "Ressemblance, manière", "N4",
            "« Comme », « on dirait » (ようだ, ような) ; « de façon à » (ように).",
            "独立国のような状態 Une situation comme celle d'un pays indépendant.") { t, i ->
            i.takeIf { t[i].pos1 == "名詞" && t[i].baseForm == "よう" && t[i].pos3 == "助動詞語幹" }
        }
        rule("mitai", "〜みたい", "Comme, on dirait (familier)", "N4", "Équivalent familier de ようだ.",
            "猫みたいな人 Quelqu'un comme un chat.") { t, i -> i.takeIf { t[i].baseForm == "みたい" && t[i].pos1 == "名詞" } }
        rule("rashii", "〜らしい", "Il paraît que, typique de", "N4",
            "Supposition fondée sur des indices (« il paraît que ») ; après un nom : « digne de », « typique de ».",
            "来ないらしい。 Il paraît qu'il ne vient pas.") { t, i -> i.takeIf { t[i].aux("らしい") } }
        rule("koto-dekiru", "〜ことができる", "Pouvoir (capacité)", "N4", "« Être capable de », « avoir la possibilité de ».",
            "泳ぐことができる。 Je sais nager.") { t, i ->
            if (t[i].surface == "こと" && t.at(i + 1).particle("が") && t.at(i + 2)?.baseForm == "できる") i + 2 else null
        }
        rule("takotogaaru", "〜たことがある", "Expérience", "N4", "« Avoir déjà fait » (au moins une fois).",
            "行ったことがある。 J'y suis déjà allé.") { t, i ->
            if (t[i].aux("た") && t.at(i + 1)?.surface == "こと" && t.at(i + 2).particle("が", "も") && t.at(i + 3)?.baseForm == "ある") i + 3 else null
        }
        rule("koto", "〜こと", "Nominalisation", "N4", "こと transforme une proposition en nom (« le fait de… »).",
            "読むことが好き。 J'aime lire.") { t, i ->
            i.takeIf { t[i].surface == "こと" && t[i].pos2 == "非自立" && t.at(i - 1)?.pos1 in setOf("動詞", "助動詞", "形容詞") }
        }
        rule("tsumori", "〜つもり", "Intention", "N4", "« Avoir l'intention de », « compter faire ».",
            "行くつもりだ。 Je compte y aller.") { t, i -> i.takeIf { t[i].surface == "つもり" } }
        rule("hazu", "〜はず", "Devrait (attente logique)", "N3", "Ce qui devrait être vrai logiquement (« normalement… »).",
            "もう着いたはずだ。 Il devrait être arrivé.") { t, i -> i.takeIf { t[i].surface == "はず" && t[i].pos1 == "名詞" } }
        rule("beki", "〜べき", "Il faut (devoir moral)", "N3", "Ce qu'il convient de faire (« on devrait »).",
            "謝るべきだ。 Tu devrais t'excuser.") { t, i -> i.takeIf { t[i].baseForm == "べし" || t[i].surface == "べき" } }
        rule("o-prefix", "お〜／ご〜", "Préfixe de politesse", "N5", "お / ご devant un nom : politesse ou respect.",
            "お茶 Le thé.") { t, i -> i.takeIf { t[i].pos1 == "接頭詞" && t[i].surface in setOf("お", "ご", "御") } }

        // ---------------- Ordres, demandes, défenses ----------------
        rule("imperative", "命令形", "Ordre brutal", "N4",
            "Impératif du verbe : 待つ → 待て, 食べる → 食べろ, する → しろ, 来る → 来い. Très direct : colère, urgence, supérieur, sport.",
            "待て！ Attends !") { t, i ->
            // 手を洗え : Kuromoji y voit le verbe « pouvoir laver », laissé en suspens
            i.takeIf {
                t[i].pos1 == "動詞" && (t[i].conjForm.startsWith("命令") && t[i].baseForm !in setOf("くださる", "なさる", "いらっしゃる", "ござる") ||
                    t[i].baseForm in POTENTIAL && t[i].conjForm == "連用形" && t.ends(i + 1)) ||
                    // ついてこい : こい pris pour l'adjectif 濃い
                    t[i].surface == "こい" && t.at(i - 1)?.surface?.endsWith("て") == true && t.ends(i + 1, comma = true)
            }
        }
        rule("na-order", "〜な", "Ordre amical", "N3",
            "Radical du verbe + な : raccourci de 〜なさい. Attention : après la forme du dictionnaire, な interdit (食べるな).",
            "食べな。 Mange, va.") { t, i ->
            i.takeIf { t[i].particle("な", pos2 = "終助詞") && t.at(i - 1).let { v -> v?.pos1 == "動詞" && v.conjForm == "連用形" } && t.ends(i + 1, comma = true) }
        }
        rule("you-ni-wish", "〜ますように", "Vœu", "N3",
            "En fin de phrase, après une forme polie : prière ou vœu (« pourvu que… »).",
            "早く治りますように。 Pourvu que tu guérisses vite.") { t, i ->
            if (t[i].noun("よう") && t.at(i - 1).aux("ます") && t.at(i + 1).particle("に") && t.ends(i + 2)) i + 1 else null
        }
        rule("tekure", "〜てくれ", "Demande directe", "N4",
            "« Fais-le pour moi » : demande familière et ferme, surtout masculine. Forme douce : 〜てくれない？",
            "助けてくれ！ Aide-moi !") { t, i ->
            teForm(t, i, "くれる")?.takeIf { t[it].surface == "くれ" && t.ends(it + 1, comma = true) }
        }
        rule("okudasai", "お〜ください", "Demande très polie", "N4",
            "お + radical du verbe + ください : demande respectueuse (magasins, annonces, clients).",
            "お待ちください。 Veuillez patienter.") { t, i ->
            if (t[i].pos1 == "名詞" && t[i].surface.first() in "おごご御" && t.at(i + 1)?.surface == "ください") i + 1 else null
        }
        rule("njanai", "〜んじゃない", "Interdiction, ou « ce n'est pas que »", "N3",
            "Après un verbe, en fin de phrase et sur un ton ferme : « ne fais pas ça ! ». Sur un ton neutre : « ce n'est pas que… ». Seul le contexte tranche.",
            "動くんじゃない！ Ne bouge pas !") { t, i ->
            if (t[i].surface in setOf("ん", "の") && t.at(i - 1)?.let { it.pos1 == "動詞" && it.pos2 == "自立" && it.conjForm == "基本形" } == true && t.at(i + 1)?.surface == "じゃ" && t.at(i + 2).neg() && t.at(i + 3).let { it == null || it.pos1 == "記号" && it.surface != "？" && it.surface != "?" || it.particle("よ", "ぞ") }) i + 2 else null
        }
        rule("nakute-ii", "〜なくて（も）いい", "Pas obligé", "N4",
            "« Ce n'est pas la peine », « tu n'as pas besoin de ».",
            "言わなくてもいい。 Tu n'es pas obligé de le dire.") { t, i ->
            if (t[i].aux("ない") && t[i].surface == "なく" && t.at(i + 1).te()) (if (t.at(i + 2).particle("も")) i + 3 else i + 2).takeIf { t.at(it).good() } else null
        }
        rule("koto-wa-nai", "〜ことはない", "Pas la peine", "N3",
            "Après un verbe au présent : « inutile de », « tu n'as pas à ».",
            "心配することはない。 Inutile de t'inquiéter.") { t, i ->
            if (t[i].noun("こと") && t.at(i - 1)?.let { it.pos1 == "動詞" && it.conjForm == "基本形" } == true && t.at(i + 1).particle("は") && t.at(i + 2).neg()) i + 2 else null
        }
        rule("hou-ga-ii", "〜ほうがいい", "Conseil", "N4",
            "« Tu ferais mieux de… ». Après un verbe en た (conseil) ou en ない (« mieux vaut ne pas »).",
            "休んだほうがいい。 Tu ferais mieux de te reposer.") { t, i ->
            if (t[i].noun("ほう", "方") && t.at(i - 1).conjugable() && t.at(i + 1).particle("が") && (t.at(i + 2).good() || t.at(i + 2)?.baseForm == "まし")) i + 2 else null
        }
        rule("ba-ii", "〜ばいい／〜たらいい", "Il suffit de, tu devrais", "N4",
            "Suggestion ou solution (« tu n'as qu'à… »). Avec どう : « que faire ? ».",
            "聞けばいい。 Tu n'as qu'à demander.") { t, i ->
            if ((t[i].particle("ば", pos2 = "接続助詞") || t[i].aux("た", "だ") && t[i].surface in setOf("たら", "だら")) && t.at(i + 1).good() && t.at(i + 1)?.surface in setOf("いい", "良い", "よい")) i + 1 else null
        }
        rule("ba-yokatta", "〜ばよかった／〜たらよかった", "Regret", "N4",
            "« J'aurais dû… » : ce qu'on n'a pas fait et qu'on regrette.",
            "聞けばよかった。 J'aurais dû demander.") { t, i ->
            if ((t[i].particle("ば", pos2 = "接続助詞") || t[i].conjForm.startsWith("仮定縮約") || t[i].aux("た", "だ") && t[i].surface in setOf("たら", "だら")) && t.at(i + 1).good() && t.at(i + 1)?.surface == "よかっ" && t.at(i + 2).aux("た")) i + 2 else null
        }

        // ---------------- Autour de la forme en て ----------------
        rule("temo", "〜ても", "Même si", "N4",
            "« Même si », « quoi que ». Avec un interrogatif (何, どんなに…) : « quoi qu'il arrive », « on a beau… ».",
            "雨が降っても行く。 J'irai même s'il pleut.") { t, i ->
            if (t[i].te() && t.at(i - 1).conjugable() && t.at(i + 1).particle("も")) i + 1 else null
        }
        rule("tekara", "〜てから", "Après avoir", "N4",
            "« Une fois que », « après avoir… » : la seconde action attend la première.",
            "食べてから行く。 J'y vais après avoir mangé.") { t, i ->
            if (t[i].te() && t.at(i - 1).conjugable() && t.at(i + 1).particle("から")) i + 1 else null
        }
        rule("teyaru", "〜てやる", "Faire pour quelqu'un, ou menace", "N3",
            "Service rendu à un proche ou à un inférieur ; dans les mangas, souvent un défi ou une menace (« je vais te… »).",
            "殺してやる！ Je vais te tuer !") { t, i ->
            teForm(t, i, "やる")
        }
        rule("temiseru", "〜てみせる", "Tu vas voir", "N3",
            "Faire quelque chose pour le montrer ; au présent, promesse déterminée (« je vais y arriver, tu verras »).",
            "勝ってみせる。 Je vais gagner, tu verras.") { t, i ->
            teForm(t, i, "みせる", "見せる")
        }
        rule("tehoshii", "〜てほしい", "Vouloir que quelqu'un fasse", "N4",
            "Souhait portant sur l'action d'un autre (« je voudrais que tu… »).",
            "来てほしい。 Je voudrais que tu viennes.") { t, i ->
            if (t[i].te() && t.at(i + 1)?.baseForm in setOf("ほしい", "欲しい")) i + 1 else null
        }

        // ---------------- Verbes composés ----------------
        rule("potential", "可能形", "Pouvoir", "N4",
            "Forme potentielle du verbe : 話す → 話せる, 行く → 行ける. « Pouvoir », « savoir faire ».",
            "漢字が読める。 Je sais lire les kanji.") { t, i ->
            i.takeIf { t[i].pos1 == "動詞" && t[i].baseForm in POTENTIAL && !(t[i].conjForm == "連用形" && t.at(i + 1).isEnd()) }
        }
        rule("sugiru", "〜すぎる", "Trop", "N4",
            "« Trop » : excès, après un radical de verbe ou d'adjectif.",
            "食べすぎた。 J'ai trop mangé.") { t, i ->
            i.takeIf { t[i].pos1 == "動詞" && t[i].pos2 != "自立" && t[i].baseForm in setOf("すぎる", "過ぎる") }
        }
        rule("yasui", "〜やすい／〜にくい", "Facile, difficile à", "N4",
            "やすい : facile à, qui a tendance à. にくい, づらい, がたい : difficile à.",
            "読みやすい Facile à lire.") { t, i ->
            i.takeIf { t[i].pos1 == "形容詞" && t[i].pos2 == "非自立" && t[i].baseForm in setOf("やすい", "にくい", "づらい", "がたい", "難い") }
        }
        rule("hajimeru", "〜始める／〜出す", "Commencer, continuer, finir", "N4",
            "Étape de l'action : 始める et 出す (commencer, 出す plus soudain), 続ける (continuer), 終わる (finir de).",
            "泣き始めた。 Il s'est mis à pleurer.") { t, i ->
            i.takeIf { t[i].pos1 == "動詞" && t[i].pos2 == "非自立" && t[i].baseForm in setOf("始める", "はじめる", "出す", "だす", "続ける", "つづける", "終わる", "おわる", "終える") && t.at(i - 1)?.conjForm == "連用形" }
        }
        rule("garu", "〜がる", "Montrer une envie, une émotion", "N3",
            "Pour parler des sentiments d'un autre : 行きたがる « il a l'air de vouloir y aller ».",
            "行きたがっている。 Il veut y aller.") { t, i ->
            if (t[i].aux("たい") && t.at(i + 1)?.baseForm == "がる") i + 1 else i.takeIf { t[i].baseForm == "がる" && t[i].pos2 == "接尾" }
        }

        // ---------------- こと, よう, わけ… ----------------
        rule("you-ni-suru", "〜ようにする", "Faire en sorte de", "N4",
            "S'efforcer de, prendre l'habitude de.",
            "早く寝るようにしている。 J'essaie de me coucher tôt.") { t, i ->
            if (t[i].noun("よう") && t.at(i - 1).conjugable() && t.at(i + 1).particle("に") && t.at(i + 2)?.baseForm == "する") i + 2 else null
        }
        rule("you-ni-naru", "〜ようになる", "En venir à, finir par pouvoir", "N4",
            "Changement progressif : une capacité ou une habitude nouvelle.",
            "話せるようになった。 Je suis devenu capable de parler.") { t, i ->
            if (t[i].noun("よう") && t.at(i - 1).conjugable() && t.at(i + 1).particle("に") && t.at(i + 2)?.baseForm == "なる") i + 2 else null
        }
        rule("koto-ni-suru", "〜ことにする", "Décider de", "N4",
            "Décision prise par celui qui parle.",
            "行くことにした。 J'ai décidé d'y aller.") { t, i ->
            if (t[i].noun("こと") && t.at(i - 1).conjugable() && t.at(i + 1).particle("に") && t.at(i + 2)?.baseForm == "する") i + 2 else null
        }
        rule("koto-ni-naru", "〜ことになる", "Il est décidé que", "N4",
            "Décision venue d'ailleurs, ou résultat inévitable (« il se trouve que »).",
            "引っ越すことになった。 Il a été décidé que je déménage.") { t, i ->
            if (t[i].noun("こと") && t.at(i - 1).conjugable() && t.at(i + 1).particle("に") && t.at(i + 2)?.baseForm == "なる") i + 2 else null
        }
        rule("wake-ga-nai", "〜わけがない", "Impossible que", "N3",
            "« Il n'y a aucune raison que », « c'est impossible que » : rejet catégorique.",
            "死ぬわけがない。 Impossible qu'il meure.") { t, i ->
            if (t[i].noun("わけ", "訳") && t.at(i - 1).conjugable()) (if (t.at(i + 1).particle("が", "は", "も")) i + 2 else i + 1).takeIf { t.at(it).neg() } else null
        }
        rule("wake-ni-wa-ikanai", "〜わけにはいかない", "Ne pas pouvoir se permettre", "N3",
            "On ne peut pas, pour une raison morale ou sociale. Après ない : « on est bien obligé de ».",
            "負けるわけにはいかない。 Je n'ai pas le droit de perdre.") { t, i ->
            if (t[i].noun("わけ", "訳") && t.at(i + 1).particle("に") && t.at(i + 2).particle("は", "も") && t.at(i + 3)?.baseForm in setOf("いく", "行く")) (i + 3 + t.negLength(i + 4)).takeIf { it > i + 3 } else null
        }
        rule("wake-janai", "〜わけじゃない／〜わけではない", "Ce n'est pas que", "N3",
            "Nie une conclusion que l'autre pourrait tirer (« ça ne veut pas dire que »).",
            "嫌いなわけじゃない。 Ce n'est pas que je n'aime pas.") { t, i ->
            if (!t[i].noun("わけ", "訳")) null else if (t.at(i + 1)?.surface == "じゃ" && t.negLength(i + 2) > 0) i + 1 + t.negLength(i + 2) else if (t.at(i + 1)?.surface == "で" && t.at(i + 2).particle("は") && t.at(i + 3).neg()) i + 3 else null
        }
        rule("wake-da", "〜わけだ", "C'est donc que", "N3",
            "Conclusion logique (« autrement dit », « pas étonnant que »).",
            "だから遅れたわけだ。 C'est donc pour ça que tu étais en retard.") { t, i ->
            if (t[i].noun("わけ", "訳") && t.at(i - 1).conjugable() && t.at(i + 1).aux("だ", "です") && t.at(i + 1)?.surface != "で" && !t.at(i + 2).aux("う")) i + 1 else null
        }
        rule("mama", "〜まま", "Tel quel, en restant", "N3",
            "Un état qui ne change pas (« en laissant… », « tout en restant »).",
            "立ったまま話す。 Parler en restant debout.") { t, i ->
            i.takeIf { t[i].noun("まま") && t.at(i - 1).let { p -> p.conjugable() || p.particle("の") || p?.pos1 == "連体詞" } }
        }
        rule("naru", "〜になる／〜くなる", "Devenir", "N5",
            "Changement d'état : nom ou adjectif en -na + に, adjectif en -i en 〜く.",
            "医者になる。 Devenir médecin.") { t, i ->
            when {
                t.at(i + 1)?.baseForm != "なる" -> null
                t[i].particle("に") && t.at(i - 1)?.pos1 == "名詞" && !t.at(i - 1).noun("こと", "よう") -> i + 1
                t[i].pos1 == "形容詞" && t[i].conjForm == "連用テ接続" -> i + 1
                else -> null
            }
        }
        rule("nanka", "〜なんか／〜なんて", "Dédain, ou surprise", "N3",
            "Après un nom : on le rabaisse (« un type comme… », « ce genre de… ») ou on s'étonne.",
            "お前なんか嫌いだ。 Un type comme toi, je le déteste.") { t, i ->
            i.takeIf { t[i].particle("なんか", "なんて") && t.at(i - 1)?.pos1 == "名詞" }
        }
        rule("zuni", "〜ずに", "Sans faire", "N3",
            "Équivalent écrit de 〜ないで : « sans… ». する donne せずに.",
            "何も言わずに出た。 Il est sorti sans rien dire.") { t, i ->
            if (t[i].surface == "ず" && t[i].pos1 == "助動詞" && t.at(i + 1).particle("に")) i + 1 else null
        }

        // ---------------- Suppositions ----------------
        rule("kamoshirenai", "〜かもしれない", "Peut-être", "N4",
            "Possibilité (« il se peut que ») ; à l'oral, かも suffit.",
            "雨が降るかもしれない。 Il va peut-être pleuvoir.") { t, i ->
            if (t[i].particle("かも") && t.at(i + 1)?.baseForm in setOf("しれる", "知れる") && t.negLength(i + 2) > 0) i + 1 + t.negLength(i + 2) else i.takeIf { t[i].particle("かも") && t.ends(i + 1) }
        }
        rule("ni-chigainai", "〜に違いない", "Sûrement", "N3",
            "Forte conviction fondée sur des indices (« ça ne peut être que »).",
            "彼に違いない。 C'est sûrement lui.") { t, i ->
            if (t[i].particle("に") && t.at(i + 1).noun("違い", "ちがい") && t.at(i + 2).neg()) i + 2 else null
        }
        rule("ni-kimatteru", "〜に決まっている", "C'est évident", "N3",
            "Certitude du locuteur (« évidemment que… »).",
            "嘘に決まってる。 C'est évidemment un mensonge.") { t, i ->
            if (t[i].particle("に") && t.at(i + 1)?.baseForm in setOf("決まる", "きまる") && (t.at(i + 2).subVerb("てる") || t.at(i + 2).te() && t.at(i + 3).subVerb("いる"))) (if (t.at(i + 2).te()) i + 3 else i + 2) else null
        }

        // ---------------- Relier des propositions ----------------
        rule("noni-na", "〜なのに", "Alors que, pourtant", "N4",
            "のに après un nom ou un adjectif en -na : « alors que », avec surprise ou reproche.",
            "子供なのに強い。 Il est fort alors que c'est un enfant.") { t, i ->
            when {
                !t[i].aux("だ") || t[i].surface != "な" -> null
                t.at(i + 1).particle("のに") -> i + 1
                t.at(i + 1).noun("の") && t.at(i + 2).particle("に") -> i + 2
                else -> null
            }
        }
        rule("kuseni", "〜くせに", "Alors que (reproche)", "N3",
            "« Alors que », avec mépris ou reproche.",
            "知ってるくせに。 Alors que tu le sais très bien !") { t, i ->
            if (t[i].noun("くせ", "癖") && t.at(i - 1).let { it.conjugable() || it.subVerb("てる") || it.particle("の") } && t.at(i + 1).particle("に")) i + 1 else null
        }
        rule("ba-hodo", "〜ば〜ほど", "Plus… plus…", "N3",
            "Le même mot deux fois : en ば, puis devant ほど.",
            "見れば見るほど美しい。 Plus on la regarde, plus elle est belle.") { t, i ->
            if (t[i].particle("ば", pos2 = "接続助詞") && t.at(i + 1)?.baseForm == t.at(i - 1)?.baseForm && t.at(i + 2).particle("ほど")) i + 2 else null
        }
        rule("tame", "〜ため（に）", "But ou cause", "N4",
            "Après un verbe au présent : but (« pour »). Après の ou une action passée : « pour (le bien de) » ou « à cause de ».",
            "勝つために練習する。 S'entraîner pour gagner.") { t, i ->
            if (t[i].noun("ため", "為") && t.at(i - 1).let { it.conjugable() || it.particle("の") }) (if (t.at(i + 1).particle("に")) i + 1 else i) else null
        }
        rule("sei", "〜せい（で）", "À cause de (reproche)", "N3",
            "Cause négative, dont on rejette la faute (« c'est de la faute de »).",
            "君のせいだ。 C'est ta faute.") { t, i ->
            if (t[i].noun("せい") && t.at(i - 1).let { it.conjugable() || it.particle("の") }) (if (t.at(i + 1)?.surface == "で") i + 1 else i) else null
        }
        rule("okage", "〜おかげ（で）", "Grâce à", "N3",
            "Cause positive, avec gratitude (parfois ironique).",
            "君のおかげで助かった。 Grâce à toi, je suis sauvé.") { t, i ->
            if (t[i].noun("おかげ", "お陰") && t.at(i - 1).let { it.conjugable() || it.particle("の") }) (if (t.at(i + 1)?.surface == "で") i + 1 else i) else null
        }
        rule("mae-ni", "〜前に", "Avant de", "N5",
            "Après un verbe au présent, même si la phrase est au passé ; ou nom + の.",
            "寝る前に読む。 Lire avant de dormir.") { t, i ->
            if (t[i].noun("前", "まえ") && t.at(i - 1).let { it?.pos1 == "動詞" && it.conjForm == "基本形" } && t.at(i + 1).particle("に")) i + 1 else null
        }
        rule("ato-de", "〜後（で）", "Après", "N5",
            "Après un verbe en た : « après avoir… ».",
            "食べた後で寝る。 Dormir après avoir mangé.") { t, i ->
            if (t[i].noun("後", "あと") && t.at(i - 1).aux("た", "だ") && t.at(i - 1)?.surface in setOf("た", "だ")) (if (t.at(i + 1).particle("で", "に")) i + 1 else i) else null
        }
        rule("aida", "〜間（に）", "Pendant que", "N4",
            "間 : pendant toute la durée ; 間に : à un moment de cette durée.",
            "寝ている間に来た。 Il est venu pendant que je dormais.") { t, i ->
            if (t[i].noun("間", "あいだ") && t.at(i - 1).let { it?.pos1 == "動詞" && it.conjForm == "基本形" }) (if (t.at(i + 1).particle("に")) i + 1 else i) else null
        }
        rule("uchi-ni", "〜うちに", "Pendant qu'il est temps", "N3",
            "« Pendant que », « avant que ça ne change » ; 〜ないうちに : « avant que ».",
            "若いうちに旅をする。 Voyager pendant qu'on est jeune.") { t, i ->
            if (t[i].noun("うち") && t[i].pos2 == "非自立" && t.at(i - 1).conjugable() && t.at(i + 1).particle("に")) i + 1 else null
        }
        rule("toki", "〜時", "Quand", "N5",
            "« Au moment où », « quand ».",
            "子供の時 Quand j'étais enfant.") { t, i ->
            i.takeIf { t[i].noun("時", "とき") && t.at(i - 1).let { p -> p.conjugable() || p.particle("の") } }
        }
        rule("tokoro-da", "〜ところだ", "Sur le point de, en train de, venir de", "N4",
            "Selon le verbe : -る « sur le point de », -ている « en train de », -た « venir de ».",
            "出かけるところだ。 J'allais sortir.") { t, i ->
            if (t[i].noun("ところ", "所", "とこ") && t.at(i - 1).let { it?.pos1 == "動詞" && it.conjForm == "基本形" || it.aux("た") } && t.at(i + 1).aux("だ", "です")) i + 1 else null
        }
        rule("ta-bakari", "〜たばかり", "Venir de", "N4",
            "L'action vient d'avoir lieu, au moins pour celui qui parle.",
            "着いたばかりだ。 Je viens d'arriver.") { t, i ->
            if (t[i].aux("た") && t.at(i + 1).particle("ばかり")) i + 1 else null
        }
        rule("ni-iku", "〜に行く／〜に来る", "Aller, venir faire", "N5",
            "Radical du verbe + に + verbe de déplacement : but du déplacement.",
            "飲みに行こう。 Allons boire un verre.") { t, i ->
            if (t[i].particle("に") && t.at(i - 1).let { it?.pos1 == "動詞" && it.conjForm == "連用形" } && t.at(i + 1)?.baseForm in setOf("行く", "いく", "来る", "くる", "帰る", "戻る")) i + 1 else null
        }
        rule("ni-totte", "〜にとって", "Pour, du point de vue de", "N3",
            "Point de vue de quelqu'un (« pour moi, … »).",
            "私にとって大切だ。 C'est important pour moi.") { t, i ->
            i.takeIf { t[i].pos1 == "助詞" && t[i].surface == "にとって" }
        }
        rule("ni-tsuite", "〜について", "Au sujet de", "N4",
            "« À propos de », « concernant ».",
            "日本について話す。 Parler du Japon.") { t, i ->
            i.takeIf { t[i].pos1 == "助詞" && t[i].surface == "について" && t.at(i + 1)?.surface !in setOf("こい", "来い", "くる", "来る", "き", "来", "いく", "行く", "いっ", "行っ") }
        }
        rule("ni-yotte", "〜によって", "Selon, par, au moyen de", "N3",
            "« Selon » (ça dépend), agent d'un passif écrit, ou moyen.",
            "人によって違う。 Ça dépend des gens.") { t, i ->
            i.takeIf { t[i].pos1 == "助詞" && t[i].surface == "によって" }
        }
        rule("to-shite", "〜として", "En tant que", "N3",
            "Rôle ou qualité (« comme », « en tant que »).",
            "医者として働く。 Travailler comme médecin.") { t, i ->
            i.takeIf { t[i].pos1 == "助詞" && t[i].surface == "として" }
        }

        // ---------------- Fins de phrase ----------------
        rule("no-ka", "〜のか", "Question qui cherche une explication", "N4",
            "の + か : « est-ce que c'est que… ? ». Sans intonation montante, souvent une prise de conscience (« ah, c'est donc… »).",
            "行くのか。 Alors, tu y vas ?") { t, i ->
            if (t[i].noun("の", "ん") && t[i].pos2 == "非自立" && t.at(i - 1).conjugable() && t.at(i + 1)?.surface == "か" && t.ends(i + 1)) i + 1 else null
        }
        rule("no-final", "〜の", "Question ou explication douce", "N5",
            "En fin de phrase : question familière (ton montant) ou explication douce, plutôt féminine ou enfantine.",
            "どうしたの？ Qu'est-ce qu'il y a ?") { t, i ->
            i.takeIf { t[i].particle("の", pos2 = "終助詞") }
        }
        rule("janaika", "〜じゃないか", "Constat appuyé, « n'est-ce pas ? »", "N3",
            "Pas une vraie négation : on prend l'autre à témoin (« je te l'avais dit ! », « mais c'est… ! ») ou on demande son accord. 〜んじゃないか : « je crois bien que… ».",
            "言ったじゃないか。 Je te l'avais dit !") { t, i ->
            val start = if (t[i].noun("ん", "の") && t[i].pos2 == "非自立") i + 1 else i
            if (t.at(start)?.surface == "じゃ" && t.at(start + 1).neg() && t.at(start + 2)?.surface == "か" && t.ends(start + 2)) start + 2 else null
        }
        rule("jan", "〜じゃん", "Non ? (familier)", "N3",
            "Contraction de じゃないか : « tu vois bien », « hein ? ». Pas une négation.",
            "いいじゃん！ C'est bien, non ?") { t, i ->
            i.takeIf { t[i].surface == "じゃん" }
        }
        rule("janai", "〜じゃない／〜ではない", "Ce n'est pas", "N5",
            "Négation de だ (« ne pas être »). Avec un ton montant, peut au contraire demander l'accord (« non ? »).",
            "俺じゃない。 Ce n'est pas moi.") { t, i ->
            if (t[i].surface == "じゃ" && t.negLength(i + 1) > 0) i + t.negLength(i + 1) else if (t[i].surface == "で" && t[i].pos1 in setOf("助詞", "助動詞") && t.at(i + 1).particle("は") && t.negLength(i + 2) > 0 && !t.at(i - 1).conjugable()) i + 1 + t.negLength(i + 2) else null
        }
        rule("zo", "〜ぞ", "Avertissement, détermination", "N3",
            "Particule finale énergique, masculine : on avertit ou on se motive.",
            "行くぞ！ On y va !") { t, i ->
            i.takeIf { t[i].particle("ぞ", pos2 = "終助詞") }
        }
        rule("ze", "〜ぜ", "Entrain complice", "N3",
            "Particule finale masculine et décontractée : on entraîne l'autre.",
            "帰ろうぜ。 Allez, on rentre.") { t, i ->
            i.takeIf { t[i].particle("ぜ", pos2 = "終助詞") }
        }
        rule("na-final", "〜な（あ）", "Remarque, émotion", "N4",
            "Après un adjectif, un nom + だ ou un passé : on se parle à soi-même ou on cherche l'accord (« dis donc », « hein »). Rien à voir avec l'interdiction 〜るな.",
            "寒いな。 Il fait froid, dis donc.") { t, i ->
            i.takeIf { t[i].pos1 == "助詞" && t[i].pos2 == "終助詞" && t[i].surface in setOf("な", "なあ", "なぁ") && t.at(i + 1).isEnd() && !t.at(i - 1).particle("か", "かも") && t.at(i - 1).let { it != null && it.conjForm != "体言接続特殊" && !(it.pos1 == "動詞" && it.conjForm == "連用形") && !(it.pos1 == "動詞" && it.conjForm == "基本形" && it.baseForm !in STATIVE) } }
        }
        rule("sa", "〜さ", "Affirmation détachée", "N3",
            "Particule finale : ton assuré ou désinvolte.",
            "きっと来るさ。 Il viendra, va.") { t, i ->
            i.takeIf { t[i].particle("さ", pos2 = "終助詞") && t.at(i + 1).isEnd() }
        }
        rule("wa-final", "〜わ", "Affirmation adoucie", "N3",
            "Particule finale, plutôt féminine dans les mangas ; au Kansai, neutre.",
            "行くわ。 J'y vais.") { t, i ->
            i.takeIf { t[i].particle("わ", pos2 = "終助詞") }
        }
        rule("kke", "〜っけ", "C'était quoi, déjà ?", "N3",
            "On essaie de se souvenir ou on se fait confirmer.",
            "何だっけ？ C'était quoi, déjà ?") { t, i ->
            i.takeIf { t[i].surface in setOf("っけ", "け") && t[i].pos1 == "助詞" }
        }
        rule("datte-end", "〜だって", "Il paraît ; quoi ?!", "N3",
            "En fin de phrase : on rapporte ce qu'on a entendu, ou on le reprend avec surprise.",
            "犯人だって？ Le coupable, tu dis ?") { t, i ->
            i.takeIf { t[i].surface == "だって" && t[i].pos1 == "助詞" && t.ends(i + 1) }
        }
    }
}
