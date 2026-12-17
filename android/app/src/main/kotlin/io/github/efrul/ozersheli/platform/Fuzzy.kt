package io.github.efrul.ozersheli.platform

/** Small fuzzy matching for names (apps, contacts): exact, prefix, word, contains, then edit distance. */
object Fuzzy {
    /** Best score of [key] against [names], 0..1. Both sides must already be normalized. */
    fun score(key: String, names: List<String>): Double = names.filter { it.isNotEmpty() }.maxOfOrNull { name ->
        when {
            name == key -> 1.0
            name.split(' ').any { it == key } -> 0.93
            name.startsWith(key) && key.length >= 2 -> 0.9
            name.contains(key) && key.length >= 3 -> 0.8
            else -> similarity(key, name)
        }
    } ?: 0.0

    /** 1 − normalized Levenshtein distance. */
    fun similarity(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val prev = IntArray(b.length + 1) { it }
        val cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            cur.copyInto(prev)
        }
        return 1.0 - prev[b.length].toDouble() / maxOf(a.length, b.length)
    }
}
