package io.github.efrul.ozersheli.builtins

import com.kosherjava.zmanim.hebrewcalendar.JewishCalendar
import com.kosherjava.zmanim.hebrewcalendar.JewishCalendar.Parshah
import java.time.DayOfWeek

/**
 * The portions of the Torah, each read on a Shabbat of its own, and the Shabbatot that have a name ("שבת הגדול"), for
 * `hebcal.next` ("מתי פרשת נח") and for the zmanim of that Shabbat. Their ids are those of the `parsha` list of
 * core.hebcal.
 */
internal enum class Parsha(
    private val parshah: Parshah,
    private val hebrew: String,
    private val special: Boolean = false,
) {
    BERESHIT(Parshah.BERESHIS, "בראשית"),
    NOACH(Parshah.NOACH, "נח"),
    LECH_LECHA(Parshah.LECH_LECHA, "לך לך"),
    VAYERA(Parshah.VAYERA, "וירא"),
    CHAYEI_SARA(Parshah.CHAYEI_SARA, "חיי שרה"),
    TOLDOT(Parshah.TOLDOS, "תולדות"),
    VAYETZE(Parshah.VAYETZEI, "ויצא"),
    VAYISHLACH(Parshah.VAYISHLACH, "וישלח"),
    VAYESHEV(Parshah.VAYESHEV, "וישב"),
    MIKETZ(Parshah.MIKETZ, "מקץ"),
    VAYIGASH(Parshah.VAYIGASH, "ויגש"),
    VAYECHI(Parshah.VAYECHI, "ויחי"),
    SHEMOT(Parshah.SHEMOS, "שמות"),
    VAERA(Parshah.VAERA, "וארא"),
    BO(Parshah.BO, "בא"),
    BESHALACH(Parshah.BESHALACH, "בשלח"),
    YITRO(Parshah.YISRO, "יתרו"),
    MISHPATIM(Parshah.MISHPATIM, "משפטים"),
    TERUMA(Parshah.TERUMAH, "תרומה"),
    TETZAVEH(Parshah.TETZAVEH, "תצוה"),
    KI_TISA(Parshah.KI_SISA, "כי תשא"),
    VAYAKHEL(Parshah.VAYAKHEL, "ויקהל"),
    PEKUDEI(Parshah.PEKUDEI, "פקודי"),
    VAYIKRA(Parshah.VAYIKRA, "ויקרא"),
    TZAV(Parshah.TZAV, "צו"),
    SHMINI(Parshah.SHMINI, "שמיני"),
    TAZRIA(Parshah.TAZRIA, "תזריע"),
    METZORA(Parshah.METZORA, "מצורע"),
    ACHAREI_MOT(Parshah.ACHREI_MOS, "אחרי מות"),
    KEDOSHIM(Parshah.KEDOSHIM, "קדושים"),
    EMOR(Parshah.EMOR, "אמור"),
    BEHAR(Parshah.BEHAR, "בהר"),
    BECHUKOTAI(Parshah.BECHUKOSAI, "בחוקותי"),
    BAMIDBAR(Parshah.BAMIDBAR, "במדבר"),
    NASO(Parshah.NASSO, "נשא"),
    BEHAALOTCHA(Parshah.BEHAALOSCHA, "בהעלותך"),
    SHLACH(Parshah.SHLACH, "שלח"),
    KORACH(Parshah.KORACH, "קרח"),
    CHUKAT(Parshah.CHUKAS, "חוקת"),
    BALAK(Parshah.BALAK, "בלק"),
    PINCHAS(Parshah.PINCHAS, "פנחס"),
    MATOT(Parshah.MATOS, "מטות"),
    MASEI(Parshah.MASEI, "מסעי"),
    DEVARIM(Parshah.DEVARIM, "דברים"),
    VAETCHANAN(Parshah.VAESCHANAN, "ואתחנן"),
    EKEV(Parshah.EIKEV, "עקב"),
    REEH(Parshah.REEH, "ראה"),
    SHOFTIM(Parshah.SHOFTIM, "שופטים"),
    KI_TETZE(Parshah.KI_SEITZEI, "כי תצא"),
    KI_TAVO(Parshah.KI_SAVO, "כי תבוא"),
    NITZAVIM(Parshah.NITZAVIM, "ניצבים"),
    VAYELECH(Parshah.VAYEILECH, "וילך"),
    HAAZINU(Parshah.HAAZINU, "האזינו"),
    SHABBAT_SHKALIM(Parshah.SHKALIM, "שקלים", special = true),
    SHABBAT_ZACHOR(Parshah.ZACHOR, "זכור", special = true),
    SHABBAT_PARA(Parshah.PARA, "פרה", special = true),
    SHABBAT_HACHODESH(Parshah.HACHODESH, "החודש", special = true),
    SHABBAT_HAGADOL(Parshah.HAGADOL, "הגדול", special = true),
    SHABBAT_CHAZON(Parshah.CHAZON, "חזון", special = true),
    SHABBAT_NACHAMU(Parshah.NACHAMU, "נחמו", special = true),
    SHABBAT_SHUVA(Parshah.SHUVA, "שובה", special = true),
    SHABBAT_SHIRA(Parshah.SHIRA, "שירה", special = true),
    ;

    val id: String = name.lowercase()

    /** "פרשת נח", "שבת הגדול". */
    val label: String = (if (special) "שבת " else "פרשת ") + hebrew

    /** Whether this one is read on the day of [calendar], alone or together with the one beside it ("ויקהל פקודי"). */
    fun isOn(calendar: JewishCalendar): Boolean {
        if (calendar.localDate.dayOfWeek != DayOfWeek.SATURDAY) return false
        if (special) return calendar.specialShabbos == parshah
        return calendar.parshah == parshah || calendar.parshah in PAIRS[parshah].orEmpty()
    }

    companion object {
        private val PAIRS: Map<Parshah, Set<Parshah>> = listOf(
            Triple(Parshah.VAYAKHEL, Parshah.PEKUDEI, Parshah.VAYAKHEL_PEKUDEI),
            Triple(Parshah.TAZRIA, Parshah.METZORA, Parshah.TAZRIA_METZORA),
            Triple(Parshah.ACHREI_MOS, Parshah.KEDOSHIM, Parshah.ACHREI_MOS_KEDOSHIM),
            Triple(Parshah.BEHAR, Parshah.BECHUKOSAI, Parshah.BEHAR_BECHUKOSAI),
            Triple(Parshah.CHUKAS, Parshah.BALAK, Parshah.CHUKAS_BALAK),
            Triple(Parshah.MATOS, Parshah.MASEI, Parshah.MATOS_MASEI),
            Triple(Parshah.NITZAVIM, Parshah.VAYEILECH, Parshah.NITZAVIM_VAYEILECH),
        ).flatMap { (first, second, both) -> listOf(first to setOf(both), second to setOf(both)) }.toMap()

        fun find(id: String): Parsha? = id.trim().lowercase().let { key -> entries.firstOrNull { it.id == key } }
    }
}
