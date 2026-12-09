package com.raven.assistant

object ArabicText {
    private val wakeWords = setOf(
        "ريفن", "ريفين", "ريفان", "رفن", "رايفن", "ريفون", "ريفنن",
        "raven", "riven", "reven"
    )
    val callVerbs = listOf("اتصل", "كلم", "اطلب", "رن", "call")
    private val fillers = setOf("على", "علي", "الى", "في", "لي", "يا", "ب", "رقم", "الرقم", "الاسم", "من", "فضلك")

    fun normalize(s: String): String {
        val sb = StringBuilder()
        for (c in s.lowercase()) {
            when {
                c in '\u064B'..'\u065F' || c == '\u0640' -> {}
                c == 'أ' || c == 'إ' || c == 'آ' || c == 'ٱ' -> sb.append('ا')
                c == 'ى' || c == 'ئ' -> sb.append('ي')
                c == 'ة' -> sb.append('ه')
                c == 'ڤ' -> sb.append('ف')
                c == 'ؤ' -> sb.append('و')
                c.isLetterOrDigit() -> sb.append(c)
                else -> sb.append(' ')
            }
        }
        return sb.toString().trim().replace(Regex("\\s+"), " ")
    }

    fun tokens(s: String) = normalize(s).split(" ").filter { it.isNotEmpty() }

    fun wakeIndex(text: String): Int = tokens(text).indexOfFirst { it in wakeWords }

    /** النص الذي يأتي بعد كلمة "ريفن" */
    fun afterWake(text: String): String {
        val t = tokens(text)
        val i = t.indexOfFirst { it in wakeWords }
        return if (i < 0) "" else t.drop(i + 1).joinToString(" ")
    }

    /** يستخرج الاسم من أمر مثل: اتصل على محمد صالح. يرجع null إن لم يكن أمر اتصال. */
    fun extractCallName(command: String): String? {
        val t = tokens(command)
        val vi = t.indexOfFirst { w -> callVerbs.any { w.startsWith(it) } }
        if (vi < 0) return null
        val name = t.drop(vi + 1).dropWhile { it in fillers }
        return name.joinToString(" ").ifBlank { null }
    }

    fun parseChoice(text: String): Int? {
        val t = tokens(text)
        if (t.any { it in setOf("لا", "الغاء", "الغي", "توقف", "كنسل") }) return -1
        for (w in t) {
            when {
                w in setOf("1", "واحد", "الاول", "اول", "الاولى") -> return 0
                w in setOf("2", "اثنين", "اتنين", "الثاني", "ثاني", "الثانيه") -> return 1
                w in setOf("3", "ثلاثه", "ثلاث", "الثالث", "ثالث", "الثالثه") -> return 2
            }
        }
        return null
    }

    fun levenshtein(a: String, b: String): Int {
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]; dp[0] = i
            for (j in 1..b.length) {
                val tmp = dp[j]
                dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = tmp
            }
        }
        return dp[b.length]
    }
}
