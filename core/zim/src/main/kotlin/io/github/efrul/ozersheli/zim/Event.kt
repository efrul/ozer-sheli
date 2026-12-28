package io.github.efrul.ozersheli.zim

/** What an event is, when the request says it before its name: "מתי היה מבצע קדש" is of the article "מבצע קדש". */
enum class Event(
    /** As a request names it: `operation`. */
    val id: String,
    private val word: String,
) {
    WAR("war", "מלחמת"),
    OPERATION("operation", "מבצע"),
    REVOLUTION("revolution", "המהפכה"),
    REVOLUTION_OF("revolution_of", "מהפכת"),
    BATTLE("battle", "קרב"),
    REVOLT("revolt", "מרד"),
    AGREEMENT("agreement", "הסכם"),
    DECLARATION("declaration", "הצהרת"),
    TRIAL("trial", "משפט"),
    CONFERENCE("conference", "ועידת"),
    OLYMPICS("olympics", "אולימפיאדת"),
    ;

    /** The whole name of [name], as its article is called. */
    fun of(name: String): String = "$word $name"

    companion object {
        fun of(id: String): Event? = entries.firstOrNull { it.id == id }
    }
}
