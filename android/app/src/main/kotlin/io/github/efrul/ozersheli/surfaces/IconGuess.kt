package io.github.efrul.ozersheli.surfaces

import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.repo.HebrewText
import io.github.efrul.ozersheli.designsystem.icon.ShortcutIcon

/** The drawn icon that fits what the user called an action or an automation: "לילה טוב" has the moon. */
object IconGuess {
    /**
     * The icon of an action of the user's: the one that was chosen for it. One that was saved before there was a choice
     * has only a name of what it does ("lightbulb" for any request in words), so its own name is read first.
     */
    fun of(action: Action): ShortcutIcon = ShortcutIcon.entries.firstOrNull { it.id == action.icon }
        ?: of(action.label)
        ?: ShortcutIcon.byName(action.icon)
        ?: ShortcutIcon.ASSISTANT

    private val WORDS: Map<ShortcutIcon, List<String>> = mapOf(
        ShortcutIcon.CANDLE to listOf("שבת", "נרות", "נר", "חג"),
        ShortcutIcon.SYNAGOGUE to listOf("תפילה", "תפילת", "מנחה", "שחרית", "ערבית", "מניין", "כנסת", "סליחות"),
        ShortcutIcon.MOON to listOf("לילה", "לישון", "שינה"),
        ShortcutIcon.SUN to listOf("בוקר", "קימה", "לקום", "השכמה"),
        ShortcutIcon.MEDICINE to listOf("תרופה", "תרופות", "כדור", "כדורים", "ויטמין", "ויטמינים", "רופא", "רופאה"),
        ShortcutIcon.LAUNDRY to listOf("כביסה", "מכונה", "מייבש"),
        ShortcutIcon.COFFEE to listOf("קפה", "תה"),
        ShortcutIcon.FOOD to listOf("אוכל", "ארוחה", "ארוחת", "בישול", "לבשל", "צהריים"),
        ShortcutIcon.SPORT to listOf("ספורט", "אימון", "כושר", "ריצה"),
        ShortcutIcon.WALK to listOf("הליכה", "ללכת", "צעדים"),
        ShortcutIcon.BUS to listOf("אוטובוס", "אוטובוסים", "רכבת", "תחבורה"),
        ShortcutIcon.CAR to listOf("נסיעה", "נהיגה", "רכב", "מכונית", "אוטו", "נוהג", "נוהגת", "דרך"),
        ShortcutIcon.BOOK to listOf("ספר", "קריאה", "לקרוא", "לימוד", "שיעור", "דף", "חברותא"),
        ShortcutIcon.SCHOOL to listOf("כיתה", "לימודים", "אוניברסיטה", "מבחן"),
        ShortcutIcon.CHILD to listOf("ילדים", "ילד", "ילדה", "גן", "תינוק", "תינוקת"),
        ShortcutIcon.PETS to listOf("כלב", "כלבה", "חתול", "חתולה"),
        ShortcutIcon.SHOPPING to listOf("קניות", "סופר", "מכולת"),
        ShortcutIcon.WORK to listOf("עבודה", "משרד", "פגישה", "ישיבה"),
        ShortcutIcon.HOME to listOf("בית", "הביתה"),
        ShortcutIcon.QUIET to listOf("שקט", "להפריע", "ריכוז", "מנוחה"),
        ShortcutIcon.SILENT to listOf("השתקה", "להשתיק"),
        ShortcutIcon.HEADPHONES to listOf("אוזניות"),
        ShortcutIcon.MUSIC to listOf("מוזיקה", "שיר", "שירים", "פלייליסט"),
        ShortcutIcon.CALL to listOf("להתקשר", "שיחה", "חיוג"),
        ShortcutIcon.MESSAGE to listOf("הודעה", "הודעות", "לשלוח"),
        ShortcutIcon.MAIL to listOf("מייל", "דואר"),
        ShortcutIcon.NAVIGATE to listOf("לנווט", "ניווט"),
        ShortcutIcon.TORCH to listOf("פנס"),
        ShortcutIcon.BATTERY to listOf("סוללה", "טעינה", "מטען"),
        ShortcutIcon.WIFI to listOf("וויפי", "אינטרנט"),
        ShortcutIcon.BLUETOOTH to listOf("בלוטוס", "בלוטות"),
        ShortcutIcon.CAMERA to listOf("מצלמה", "לצלם", "צילום"),
        ShortcutIcon.TV to listOf("טלוויזיה", "סרט"),
        ShortcutIcon.MONEY to listOf("תשלום", "לשלם", "כסף", "חשבון"),
        ShortcutIcon.LOCK to listOf("לנעול", "נעילה"),
        ShortcutIcon.GIFT to listOf("יומולדת", "הולדת", "מתנה"),
        ShortcutIcon.HEART to listOf("אהבה", "אמא", "אבא", "סבתא", "סבא"),
    )

    private val byWord: Map<String, ShortcutIcon> =
        WORDS.flatMap { (icon, words) -> words.map { HebrewText.normalize(it) to icon } }.toMap()

    /** What says less than another word beside it: "לנווט הביתה" is about home, "להתקשר לאמא" about a call. */
    private val GENERAL = setOf(ShortcutIcon.NAVIGATE, ShortcutIcon.HEART)

    /** By the first word of [name] that says something, with or without a prefix letter; null when none does. */
    fun of(name: String): ShortcutIcon? {
        val said = HebrewText.normalize(name).split(' ').mapNotNull { word ->
            byWord[word] ?: word.takeIf { it.length > 3 && it[0] in PREFIXES }?.let { byWord[it.drop(1)] }
        }
        return said.firstOrNull { it !in GENERAL } ?: said.firstOrNull()
    }

    private const val PREFIXES = "הלבומש"
}
