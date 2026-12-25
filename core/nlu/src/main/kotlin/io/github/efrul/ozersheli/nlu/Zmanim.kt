package io.github.efrul.ozersheli.nlu

import java.time.LocalDate
import java.time.LocalDateTime

/**
 * When the times of a day by the sun and by the holy days are where the user is: "שקיעה", "סוף זמן קריאת שמע", "הדלקת
 * נרות". The recognizer knows what they are called and what is said around them ("מחר עשרים דקות לפני השקיעה",
 * docs/nlu/stage1-rules.md §4, "זמני היום"); when they come is calculated outside it, by core:builtins.
 */
fun interface Zmanim {
    /**
     * When the zman [id] (of `zmanim.get`: `sunset`, `candle_lighting`…) of [date] is, by [opinion] (`mga`, `gra`) for one
     * that has two, or by the usual one. Null on a date without it, such as candle lighting on a Tuesday. The time may be on
     * another date: Yom Kippur starts the evening before.
     */
    fun at(id: String, date: LocalDate, opinion: String?): LocalDateTime?
}
