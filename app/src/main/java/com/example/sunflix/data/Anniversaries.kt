package com.example.sunflix.data

import java.time.LocalDate
import java.time.MonthDay

/** Ein Film-Jubiläum: Titel + wie viele Jahre + ob genau heute. */
data class Anniversary(val item: EmbyItem, val years: Int, val today: Boolean, val date: LocalDate)

/** „Heute vor 30 Jahren“ – Film- und Serien-Jubiläen aus der eigenen Sammlung. */
object Anniversaries {

    /** Runde Jubiläen zuerst (50, 25, 10, 5 …), dann nach Jahren. */
    private fun roundness(years: Int) = when {
        years % 50 == 0 -> 5
        years % 25 == 0 -> 4
        years % 10 == 0 -> 3
        years % 5 == 0 -> 2
        else -> 1
    }

    /**
     * Jubiläen von heute; gibt es heute keins, die der nächsten 7 Tage.
     * Liefert (Überschrift, Liste).
     */
    fun find(catalog: List<EmbyItem>, now: LocalDate = LocalDate.now()): Pair<String, List<Anniversary>> {
        val all = catalog.mapNotNull { item ->
            val d = item.premiereDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return@mapNotNull null
            val years = now.year - d.year
            if (years <= 0) return@mapNotNull null
            Anniversary(item, years, MonthDay.from(d) == MonthDay.from(now), d)
        }
        val today = all.filter { it.today }
        if (today.isNotEmpty()) {
            return "🎂 Heute erschienen" to today.sortedWith(compareByDescending<Anniversary> { roundness(it.years) }.thenByDescending { it.years })
        }
        val week = all.filter { a ->
            (1..7).any { offset -> MonthDay.from(a.date) == MonthDay.from(now.plusDays(offset.toLong())) }
        }
        return "🎂 Jubiläen diese Woche" to week.sortedWith(
            compareByDescending<Anniversary> { roundness(it.years) }.thenBy { MonthDay.from(it.date) }
        )
    }

    /** Text für die Kachel, z. B. „heute vor 30 Jahren“ oder „am 21.11. vor 25 Jahren“. */
    fun label(a: Anniversary): String =
        if (a.today) "heute vor ${a.years} Jahren"
        else "am %02d.%02d. vor %d Jahren".format(a.date.dayOfMonth, a.date.monthValue, a.years)
}
