package com.raven.assistant

import android.content.Context
import android.provider.ContactsContract.CommonDataKinds.Phone

object ContactFinder {
    data class Contact(val name: String, val number: String)
    data class Match(val contact: Contact, val score: Double)

    private fun all(ctx: Context): List<Contact> {
        val list = mutableListOf<Contact>()
        ctx.contentResolver.query(
            Phone.CONTENT_URI,
            arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER), null, null, null
        )?.use { c ->
            while (c.moveToNext()) {
                val n = c.getString(0) ?: continue
                val p = c.getString(1) ?: continue
                list.add(Contact(n, p))
            }
        }
        return list.distinctBy { it.name + it.number.filter(Char::isDigit) }
    }

    /** يبحث بعدة صيغ للاسم (مثلاً مع حذف حرف الباء الملصق) ويرجع أفضل نتيجة لكل جهة اتصال */
    fun search(ctx: Context, name: String): List<Match> {
        val variants = mutableListOf(name)
        if (name.startsWith("ب") && name.length > 3) variants.add(name.drop(1))
        val contacts = all(ctx)
        val best = HashMap<String, Match>()
        for (v in variants) {
            val q = ArabicText.tokens(v)
            if (q.isEmpty()) continue
            for (c in contacts) {
                val s = score(q, ArabicText.tokens(c.name))
                if (s >= 0.6 && (best[c.name]?.score ?: 0.0) < s) best[c.name] = Match(c, s)
            }
        }
        return best.values.sortedByDescending { it.score }
    }

    private fun score(q: List<String>, c: List<String>): Double {
        if (c.isEmpty()) return 0.0
        val avg = q.sumOf { t -> c.maxOf { sim(t, it) } } / q.size
        val cover = minOf(1.0, q.size.toDouble() / c.size)
        return avg * (0.75 + 0.25 * cover)
    }

    private fun sim(a: String, b: String): Double {
        if (a == b) return 1.0
        if (a.length >= 3 && b.length >= 3 && (a.startsWith(b) || b.startsWith(a))) return 0.9
        val d = ArabicText.levenshtein(a, b)
        return maxOf(0.0, 1.0 - d.toDouble() / maxOf(a.length, b.length))
    }
}
