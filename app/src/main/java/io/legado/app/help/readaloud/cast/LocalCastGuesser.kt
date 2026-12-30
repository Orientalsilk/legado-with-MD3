package io.legado.app.help.readaloud.cast

/**
 * 离线（免费、不联网、不用 AI）的台词说话人判断。
 *
 * 输入与 AI 分配收到的完全一样：带 `⟦序号⟧` 锚点的连续正文（锚点插在开引号之后）。
 * 只做两件事：
 *  1. 从引号前后的「某某说/道/问…」里读出说话人；认得出才给，认不出一律不给，
 *     由那句话走默认旁白——宁可少分，也不安错人（与 AI 分配「模型没给的锚点一律留空」同口径）。
 *  2. 新人物按称呼里的性别/年龄词、上下文里的「他/她」挑一个声音池；已有角色一律沿用原池。
 *
 * 纯函数、没有 Android 依赖，便于单元测试。
 */
internal object LocalCastGuesser {

    /** 本书已有角色（主名 + 池 + 别名），命中就原样复用。 */
    data class Known(val name: String, val pool: String, val aliases: List<String> = emptyList())

    data class Guess(val ordinal: Int, val name: String, val pool: String)

    private enum class Age { YOUTH, ADULT, MIDDLE, ELDER }

    private val anchorRegex = Regex("⟦(\\d+)⟧")
    private val closers = mapOf('“' to '”', '「' to '」', '『' to '』', '"' to '"', '‘' to '’')

    /** 说话动词前常见的发声/神态修饰（可省略）：让「她扬声问道」「他倏地正色道」仍能把主语切干净。 */
    private const val SPEECH_PREFIX =
        "(?:扬声|低声|沉声|轻声|大声|冷声|厉声|颤声|柔声|朗声|娇声|粗声|压低声|哑声|" +
            "笑着|冷笑着?|苦笑着?|冷哼着?|嗤笑着?|哼着|正色|" +
            "嘟囔着?|嘀咕着?|喃喃着?|嗫嚅着?|" +
            "缓缓|淡淡|冷冷|轻轻|微微|连忙|急忙|赶紧|立刻|马上|随即|又|也|却|便|就|还)?"

    private const val VERBS =
        "(?:" + SPEECH_PREFIX + "(?:冷笑道|苦笑道|低声道|沉声道|轻声道|大声道|冷声道|淡淡道|说道|问道|答道|笑道|叹道|怒道|" +
            "喝道|喊道|骂道|吼道|叫道|嚷道|应道|回道|劝道|哼道|接着道|说|问|答|道))"

    /** 引号后面紧跟的「某某说」：subject 在动词之前，最多 8 个字。 */
    private val afterRegex = Regex("^([一-龥]{1,8}?)$VERBS")

    /** 引号前面最后一个小句「某某说：」。 */
    private val beforeRegex = Regex("^([一-龥]{1,8}?)$VERBS$")

    private val clauseSplit = Regex("[。！？…；，,、\\s“”‘’「」『』:：]")

    private val adverbTail = Regex(
        "(?:又|也|却|便|就|还|都|更|轻轻|缓缓|淡淡|冷冷|低声|沉声|轻声|大声|扬声|微微|忍不住|不由|连忙|急忙|" +
            "忙|随即|接着|终于|立刻|忽然|突然|猛然|猛地|蓦地|霍地|倏地|倏然|陡然|骤然|赫然|" +
            "正色|沉下脸|板着脸|板脸|皱眉|蹙眉|挑眉|赧然|羞惭|羞愧|惭愧|窘迫|尴尬|愕然|怔了怔|一怔|一愣|" +
            "点头|摇头|低头|抬头|侧头|歪头|摆手|挥手|拍案|拍桌|叉腰|抱拳|拱手|耸肩|" +
            "苦笑|冷笑|轻笑|嗤笑|哂笑|赔笑|干笑|讪笑|叹|哼|笑|冷|苦|轻|淡|地|着|的|了一声|一声)+$"
    )
    private val leadingJunk = Regex(
        "^(?:只见|但见|却见|只听|听到|听见|这时|此时|然后|随后|接着|于是|而|但|便|又|可|却|就|那个|这个|" +
            "另一个|另一名|那名|这名|一名|一位|那位|这位|那|这)+"
    )

    /** 出现在 subject 里说明这是「对谁说」之类的宾语从句，说话人不确定，放弃。 */
    private const val OBJECT_MARKERS = "对把将跟给向被让叫请令使找喊唤骂瞪盯拉推扶抱拍抓碰摸拦挡追随陪替从与和同"
    private const val BAD_START = "的了是在也都就还又却但只于而且并这那有被把将对向跟给和与及或如若虽既因所其"

    /** 一次性群体/泛指，不是任何一个人。 */
    private val throwaway = setOf(
        "众人", "大家", "所有人", "有人", "对方", "那人", "此人", "旁人", "众", "声音", "话音", "其他人",
        "大伙", "他们", "她们", "我们", "你们", "咱们", "两人", "三人", "二人", "几人", "一人", "来人",
    )

    private val femaleTitle = Regex(
        "女|姑娘|小姐|夫人|太太|妈|娘|姐|妹|嫂|婆|姨|婶|妃|皇后|太后|王后|姬|妾|婢|丫鬟|丫头|公主|格格|仙子|少妇|闺|媳|妇"
    )
    private val maleTitle = Regex(
        "男|少爷|公子|大叔|叔|伯|爷|父|哥|弟|兄|汉|先生|将军|老者|老头|老翁|道长|和尚|相公|官人|丈夫|" +
            "皇帝|太子|大侠|书生|郎|翁|叟|僧|师傅|掌柜|员外|老爷|公公"
    )
    private val femaleNameChars = "娘妹姐嫂婆姬妃娥莲梅芳婷娟霞燕琳蓉薇颖倩黛珊娜娇媛婉嫣妍菲菁蕊玲琴"

    private val elderTitle = Regex("老[者头翁妇妪人太婆汉爷]|爷爷|奶奶|婆婆|祖|翁|叟|太后|老太|公公|老爷子")
    private val youthTitle = Regex("少年|少女|孩|童|小姑娘|丫头|小子|小[男女]|公主|幼|娃")
    private val middleTitle = Regex("大叔|大婶|大妈|阿姨|掌柜|员外|老板|夫人|太太|妈|爸|父|母|叔|伯|婶|姨|中年")

    /**
     * @param excerpt 带 `⟦序号⟧` 锚点的正文（与 AI 分配同一份窗口）
     * @param pending 本窗口要回答的锚点序号
     * @param pools   启用的声音池名（如「男青年」「女中年」）
     */
    fun guess(
        excerpt: String,
        pending: Collection<Int>,
        known: List<Known>,
        pools: List<String>,
    ): List<Guess> {
        val wanted = pending.toSet()
        val result = ArrayList<Guess>()
        // 最近一次点名的男/女说话人，供「他说/她说」承接；超过 [PRONOUN_REACH] 个锚点就不再承接
        val lastMale = Recent()
        val lastFemale = Recent()
        var anchorCount = 0
        val created = HashMap<String, String>() // 本次新定的名字 → 池

        for (line in excerpt.lineSequence()) {
            val anchors = anchorRegex.findAll(line).toList()
            if (anchors.isEmpty()) continue
            var previousClose = 0
            for ((index, anchor) in anchors.withIndex()) {
                anchorCount++
                val ordinal = anchor.groupValues[1].toIntOrNull() ?: continue
                val openPos = anchor.range.first - 1
                val opener = line.getOrNull(openPos)
                val closeChar = opener?.let { closers[it] } ?: '”'
                val closePos = line.indexOf(closeChar, anchor.range.last + 1)
                    .let { if (it < 0) line.length else it }
                val beforeText = strip(line.substring(previousClose.coerceAtMost(maxOf(openPos, 0)), maxOf(openPos, 0)))
                val nextOpen = anchors.getOrNull(index + 1)?.range?.first?.minus(1) ?: line.length
                val afterStart = (closePos + 1).coerceAtMost(line.length)
                val afterText = strip(line.substring(afterStart, maxOf(nextOpen, afterStart)))
                previousClose = afterStart

                if (ordinal !in wanted) continue
                val subject = subjectAfter(afterText) ?: subjectBefore(beforeText) ?: continue

                val named = when (subject) {
                    "他" -> lastMale.get(anchorCount)
                    "她" -> lastFemale.get(anchorCount)
                    else -> null
                }
                val resolved: Pair<String, String>? = if (subject == "他" || subject == "她") {
                    named?.let { it to poolOf(it, known, created) }
                } else {
                    resolveName(subject, known)?.let { known ->
                        known.name to known.pool
                    } ?: newName(subject)?.let { name ->
                        val pool = created.getOrPut(name) {
                            pickPool(pools, subject, name, beforeText + afterText)
                        }
                        name to pool
                    }
                }
                val (name, pool) = resolved ?: continue
                result += Guess(ordinal, name, pool)
                when (genderOfPool(pool, subject, name, beforeText + afterText)) {
                    true -> lastMale.set(name, anchorCount)
                    false -> lastFemale.set(name, anchorCount)
                    null -> Unit
                }
            }
        }
        return result
    }

    private class Recent {
        private var name: String? = null
        private var at = Int.MIN_VALUE
        fun set(value: String, position: Int) {
            name = value
            at = position
        }

        fun get(position: Int): String? = name?.takeIf { position - at <= PRONOUN_REACH }
    }

    private const val PRONOUN_REACH = 6

    private fun strip(text: String): String = anchorRegex.replace(text, "")

    private fun subjectAfter(after: String): String? {
        val head = after.trimStart('，', ',', '、', ' ').substringBefore('。')
            .substringBefore('！').substringBefore('？').substringBefore('；')
        val match = afterRegex.find(head) ?: return null
        return cleanSubject(match.groupValues[1])
    }

    private fun subjectBefore(before: String): String? {
        val tail = before.trimEnd('：', ':', '，', ',', ' ').split(clauseSplit).lastOrNull().orEmpty()
        if (tail.isEmpty()) return null
        // 只认以「说/道」之类收尾、且紧挨着引号的那个小句
        val closed = if (before.trimEnd().let { it.endsWith("：") || it.endsWith(":") || it.endsWith("，") || it.endsWith(",") }) {
            tail
        } else {
            return null
        }
        val match = beforeRegex.find(closed) ?: return null
        return cleanSubject(match.groupValues[1])
    }

    private fun cleanSubject(raw: String): String? {
        var subject = raw
        subject = leadingJunk.replace(subject, "")
        subject = adverbTail.replace(subject, "")
        if (subject.isEmpty()) return null
        if (subject == "他" || subject == "她") return subject
        if (subject == "我" || subject == "你" || subject == "您" || subject == "它") return null
        if (subject.length > 6) return null
        if (subject.any { it in OBJECT_MARKERS }) return null
        if (subject[0] in BAD_START) return null
        if (subject in throwaway) return null
        return subject
    }

    /** subject 里含有已有角色的主名或别名就归到该角色（最长优先）。 */
    private fun resolveName(subject: String, known: List<Known>): Known? =
        known.filter { it.name.isNotBlank() }
            .mapNotNull { character ->
                val names = listOf(character.name) + character.aliases
                val hit = names.filter { it.length >= 2 && subject.contains(it) }
                    .maxByOrNull { it.length }
                hit?.let { character to it.length }
            }
            .maxByOrNull { it.second }
            ?.first

    /**
     * 新人物的名字必须是「看起来像人名」的东西，否则宁可放弃也不安错人。
     *
     * 离线正则的难点：叙述里「扬声问道」「倏地正色道」「诸葛亮羞惭道」这类小句，主语切出来是
     * 「扬声」「倏地正色」「诸葛亮羞惭」——以前会被当成新角色建档（截尾后甚至变成「明羞惭」）。
     * 这里的做法是【正向准入】：有常见姓氏、带身份称谓、或「小/老/阿」打头，才承认是新名字；
     * 再叠一层【负向排除】：含状态/发声词或「地着了得的们声」这类虚词成分的一律拒绝。
     * 已有角色（[resolveName]）和代词（他/她）不走这套准入，不受影响。
     */
    private const val SINGLE_SURNAMES =
        "赵钱孙李周吴郑王冯陈褚卫蒋沈韩杨朱秦尤许何吕施张孔曹严华金魏陶姜戚谢邹喻柏水窦章云苏潘葛奚范彭郎鲁韦昌马苗凤花方俞任袁柳鲍史唐费廉岑薛雷贺倪汤滕殷罗毕郝邬安常乐于时傅皮卞齐康伍余元卜顾孟平黄和穆萧尹姚邵湛汪祁毛禹狄米贝明臧计伏成戴谈宋茅庞熊纪舒屈项祝董梁杜阮篮蓝闵席季麻强贾路娄危江童颜郭梅盛林刁钟徐邱骆高夏蔡田樊胡凌霍虞万支柯管卢莫房裘缪解应宗丁宣邓郁单杭洪包诸左石崔吉龚程邢裴陆荣翁荀羊惠甄曲家封芮储靳松段富巫乌焦巴弓牧山谷车侯全班秋仲伊宫宁仇栾甘厉戎祖武符刘景詹束龙叶幸司韶黎薄印宿白怀蒲邰从鄂索咸赖卓蔺屠蒙池乔阴胥苍双闻莘党翟谭贡劳姬申扶冉宰郦雍桑桂牛寿通边燕冀浦尚农温庄晏柴瞿阎充连茹习艾鱼向古易慎戈廖庾居衡步都耿满弘匡国文寇广东利蔚越隆师巩聂敖融冷辛那简饶曾沙鞠丰关相查后荆红游权盖益桓"

    private val COMPOUND_SURNAMES = listOf(
        "欧阳", "司马", "诸葛", "上官", "夏侯", "慕容", "东方", "皇甫", "尉迟", "公孙", "令狐", "宇文",
        "长孙", "独孤", "南宫", "西门", "端木", "百里", "呼延", "轩辕", "申屠", "太史", "闻人", "赫连",
        "澹台", "濮阳", "淳于", "单于", "钟离", "宗政", "拓跋", "完颜",
    )

    private val TITLES = listOf(
        "先生", "小姐", "太太", "夫人", "姑娘", "公子", "少爷", "大人", "老爷", "老板", "老板娘", "掌柜",
        "小二", "伙计", "师父", "师傅", "师兄", "师弟", "师姐", "师妹", "师叔", "师伯", "道长", "道士",
        "和尚", "僧人", "尼姑", "婆婆", "公公", "大爷", "大娘", "大婶", "大妈", "大叔", "大伯", "阿姨",
        "老汉", "老头", "老者", "老翁", "老太太", "老爷子", "娘娘", "陛下", "殿下", "皇上", "皇帝", "太子",
        "王爷", "公主", "郡主", "长老", "掌门", "宗主", "帮主", "寨主", "头领", "首领", "汉子", "大汉",
        "壮汉", "妇人", "女子", "男子", "少年", "少女", "丫头", "丫鬟", "婢女", "侍卫", "护卫", "管家",
        "大夫", "郎中", "书生", "秀才", "东家", "主母", "姨娘", "嬷嬷", "将军", "元帅",
    )

    /** 「小/老/阿 + 1~2 字」的称呼（小花、老张、阿紫）。 */
    private val NICKNAME = Regex("^[小老阿][一-龥]{1,2}$")

    /** 人名里不该出现的虚词/发声成分。 */
    private const val NON_NAME_CHARS = "地着了得的们声"

    /** 描述神态/发声/情绪的固定词：出现即不是名字（倏地正色、明羞惭、扬声…）。 */
    private val STATE_WORDS = listOf(
        "扬声", "低声", "沉声", "轻声", "大声", "厉声", "颤声", "柔声", "朗声", "娇声", "粗声", "哑声",
        "喝声", "叫声", "笑声", "哭声", "正色", "板脸", "沉下脸", "板着脸", "皱眉", "蹙眉", "挑眉", "抿唇",
        "咬唇", "咬牙", "叹气", "叹息", "冷哼", "冷笑", "苦笑", "轻笑", "嗤笑", "哂笑", "赔笑", "干笑",
        "讪笑", "羞惭", "羞愧", "惭愧", "赧然", "窘迫", "尴尬", "愕然", "错愕", "诧异", "惊讶", "震惊",
        "惊慌", "惶恐", "忐忑", "无奈", "狐疑", "疑惑", "嘟囔", "嘀咕", "喃喃", "嗫嚅", "哽咽", "抽泣",
        "哭泣", "附和", "补充", "解释", "追问", "反问", "缓缓", "淡淡", "冷冷", "轻轻", "微微", "连忙",
        "急忙", "赶紧", "立刻", "马上", "随即", "忽然", "突然", "猛然", "猛地", "倏地", "倏然", "陡然",
        "骤然", "赫然", "点头", "摇头", "低头", "抬头", "摆手", "挥手", "拍案", "拍桌", "抱拳", "拱手", "耸肩",
    )

    /** 新人物的名字：2~4 个汉字，且必须通过准入/排除两层校验；不再做「截尾取后三字」的拼凑。 */
    private fun newName(subject: String): String? {
        if (subject.length !in 2..4) return null
        if (subject in throwaway) return null
        if (subject.any { it in OBJECT_MARKERS }) return null
        if (subject.any { it in NON_NAME_CHARS }) return null
        if (subject[0] == '他' || subject[0] == '她') return null
        // 「明明 / 常常 / 白白 / 刚刚」这类叠字副词不是名字
        if (subject.length == 2 && subject[0] == subject[1]) return null
        if (STATE_WORDS.any { subject.contains(it) }) return null
        // 称谓必须是整名（掌柜 / 老太太）或以称谓收尾（李老太太 / 王老板），不能只是「掌柜点头」这种夹带动作
        val plausible = looksLikeSurname(subject) ||
            TITLES.any { subject == it || subject.endsWith(it) } ||
            NICKNAME.matches(subject)
        return if (plausible) subject else null
    }

    private fun looksLikeSurname(subject: String): Boolean {
        if (COMPOUND_SURNAMES.any { subject.startsWith(it) && subject.length > it.length }) return true
        if (subject.length !in 2..3) return false
        return subject[0] in SINGLE_SURNAMES
    }

    private fun poolOf(name: String, known: List<Known>, created: Map<String, String>): String =
        known.firstOrNull { it.name == name }?.pool ?: created[name].orEmpty()

    private fun genderOfPool(pool: String, subject: String, name: String, context: String): Boolean? = when {
        pool.startsWith("男") -> true
        pool.startsWith("女") -> false
        else -> maleOf(subject, name, context)
    }

    /** true = 男，false = 女，null = 看不出。 */
    private fun maleOf(subject: String, name: String, context: String): Boolean? {
        val title = subject + name
        val female = femaleTitle.containsMatchIn(title)
        val male = maleTitle.containsMatchIn(title)
        if (female && !male) return false
        if (male && !female) return true
        val she = context.count { it == '她' }
        val he = context.count { it == '他' }
        if (she != he) return she > he
        if (name.last() in femaleNameChars) return false
        return null
    }

    private fun ageOf(subject: String, name: String): Age {
        val title = subject + name
        return when {
            youthTitle.containsMatchIn(title) -> Age.YOUTH
            elderTitle.containsMatchIn(title) -> Age.ELDER
            middleTitle.containsMatchIn(title) -> Age.MIDDLE
            else -> Age.ADULT
        }
    }

    /**
     * 按性别与年龄挑声音池名；同性别里没有对应年龄就取最接近的，性别都看不出来时按男声处理
     * （与旁白的默认男声一致，错了也只是这个人换个性别的声音，不会读不出来）。
     */
    private fun pickPool(pools: List<String>, subject: String, name: String, context: String): String {
        if (pools.isEmpty()) return ""
        val male = maleOf(subject, name, context) ?: true
        val sameGender = pools.filter { if (male) it.startsWith("男") else it.startsWith("女") }
        if (sameGender.isEmpty()) return ""
        val order = when (ageOf(subject, name)) {
            Age.YOUTH -> listOf("少", "童", "青年")
            Age.ELDER -> listOf("老年", "中年")
            Age.MIDDLE -> listOf("中年", "青年", "老年")
            Age.ADULT -> listOf("青年", "中年")
        }
        for (keyword in order) {
            sameGender.firstOrNull { it.contains(keyword) }?.let { return it }
        }
        return sameGender.first()
    }
}
