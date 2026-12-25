package io.legado.app.help.readaloud.cast

/**
 * 从 MultiTTS VoiceAgeGender 迁移并收敛为通用规则：
 * 名称强信号 → 内置在线/本地音色目录元数据 → 数据库性别 → 未知。
 * 不绑定任何一本书或一个角色，只用于选音池兜底与音色候选过滤。
 */
object VoiceTraitResolver {

    data class Traits(
        val gender: String,
        val ageBand: String,
        val source: String,
    ) {
        val hasGender: Boolean get() = gender == "male" || gender == "female"
        val hasAge: Boolean get() = ageBand != AGE_UNKNOWN
    }

    const val AGE_UNKNOWN = "unknown"
    const val AGE_CHILD = "child"
    const val AGE_TEEN = "teen"
    const val AGE_YOUNG = "young_adult"
    const val AGE_ADULT = "adult"
    const val AGE_ELDERLY = "elderly"

    private val femaleWords = listOf(
        "女声", "女生", "女童", "少女", "女士", "女孩", "女性", "女主", "女配",
        "大妈", "大姐", "御姐", "学姐", "师姐", "姐姐", "妹子", "姑娘", "婆婆", "奶奶",
        "外婆", "阿姨", "female", "woman", "girl", "lady", "miss", "ms.",
    )
    private val maleWords = listOf(
        "男声", "男生", "男童", "少男", "男士", "男孩", "男性", "男主", "男配",
        "大叔", "大哥", "学长", "师兄", "哥哥", "小伙", "爷爷", "外公", "大爷", "叔叔",
        "male", "man", "boy", "uncle",
    )
    private val childWords = listOf(
        "女童", "男童", "儿童", "童声", "童音", "宝宝", "萝莉", "正太",
        "萌娃", "小孩", "幼童", "孩童", "儿童音", "child", "kid", "little-girl", "little-boy",
    )
    private val elderWords = listOf(
        "老年", "老人", "老者", "大爷", "老太", "爷爷", "奶奶", "外公", "外婆",
        "婆婆", "姥姥", "姥爷", "阿婆", "老爷子", "老夫人", "elder", "senior",
    )
    private val middleWords = listOf(
        "中年", "大叔", "大妈", "熟男", "熟女", "阿姨", "叔叔", "大伯", "大婶",
        "婶婶", "姨母", "姑妈", "舅舅", "middle",
    )
    private val teenWords = listOf("少年", "少女", "学生", "学弟", "学妹", "小伙", "teen", "youth")
    private val youngWords = listOf("青年", "成年", "成人", "姑娘", "小姐姐", "小哥哥", "young", "adult")

    fun resolve(
        name: String,
        id: String = "",
        group: String = "",
        dbGender: String = "",
        catalog: ((String) -> String?)? = null,
    ): Traits {
        val text = "$name $id $group".trim().lowercase()
        var gender = genderFromText(text)
        var source = if (gender.isNotEmpty()) "name" else ""
        var age = ageFromText(text)
        if (age != AGE_UNKNOWN) source = "name"
        if (gender.isEmpty() || age == AGE_UNKNOWN) {
            val metaGender = catalog?.invoke(id) ?: catalog?.invoke(name)
            if (!metaGender.isNullOrBlank()) {
                val parts = metaGender.split('|')
                if (gender.isEmpty() && parts.getOrNull(0) in setOf("male", "female")) {
                    gender = parts[0]
                    source = "catalog"
                }
                if (age == AGE_UNKNOWN && parts.getOrNull(1) != null) {
                    age = normalizeAge(parts[1])
                    if (age != AGE_UNKNOWN) source = "catalog"
                }
            }
        }
        if (gender.isEmpty() && dbGender in setOf("male", "female")) {
            gender = dbGender
            source = "db"
        }
        return Traits(gender, age, source)
    }

    fun genderFromText(raw: String): String {
        val text = raw.lowercase()
        if (text.isBlank() || text.contains("男女") || text.contains("男的女的")) return ""
        if (femaleWords.any { text.contains(it) }) return "female"
        if (maleWords.any { text.contains(it) }) return "male"
        val female = text.count { it == '女' }
        val male = text.count { it == '男' }
        if (female == 1 && male == 0) return "female"
        if (male == 1 && female == 0) return "male"
        return ""
    }

    fun ageFromText(raw: String): String {
        val text = raw.lowercase()
        if (text.isBlank()) return AGE_UNKNOWN
        return when {
            childWords.any { text.contains(it) } -> AGE_CHILD
            elderWords.any { text.contains(it) } -> AGE_ELDERLY
            middleWords.any { text.contains(it) } -> AGE_ADULT
            teenWords.any { text.contains(it) } -> AGE_TEEN
            youngWords.any { text.contains(it) } -> AGE_YOUNG
            else -> AGE_UNKNOWN
        }
    }

    fun normalizeAge(raw: String): String = when (raw.trim().lowercase()) {
        "child" -> AGE_CHILD
        "teen" -> AGE_TEEN
        "young", "young_adult" -> AGE_YOUNG
        "middle", "adult" -> AGE_ADULT
        "elder", "elderly" -> AGE_ELDERLY
        else -> AGE_UNKNOWN
    }

    /** 相邻档允许，隔一档及以上禁止直接配对（童/少年 vs 中年/老年等）。 */
    fun tooFar(a: String, b: String): Boolean {
        val ia = indexOfAge(a)
        val ib = indexOfAge(b)
        if (ia < 0 || ib < 0) return false
        return kotlin.math.abs(ia - ib) >= 2
    }

    private fun indexOfAge(age: String): Int = when (age) {
        AGE_CHILD -> 0
        AGE_TEEN -> 1
        AGE_YOUNG -> 2
        AGE_ADULT -> 3
        AGE_ELDERLY -> 4
        else -> -1
    }
}