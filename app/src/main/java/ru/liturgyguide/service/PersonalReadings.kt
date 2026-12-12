package ru.liturgyguide.service

import android.content.SharedPreferences
import com.google.gson.Gson
import ru.liturgyguide.model.Parish
import ru.liturgyguide.model.WorshipKind
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** An explicit choice for one civil day in one building. Opening a suggestion never creates one. */
data class PersonalReading(
    val parishId: String,
    val date: String,
    val kind: WorshipKind,
    val time: String? = null,
    val eveningMatins: Boolean = false
) {
    fun validFor(parish: Parish): Boolean {
        if (parish.id != parishId || parishId.isBlank() || parishId.length > UserServiceStartCodec.MAX_PARISH_ID_LENGTH) return false
        val day = ScheduleTime.date(date) ?: return false
        if (day.year !in 1900..2199 || eveningMatins && kind != WorshipKind.MATINS) return false
        val zone = runCatching { ZoneId.of(parish.timezone) }.getOrNull() ?: return false
        val start = time?.let { ScheduleTime.manualTime(it) ?: return false } ?: return true
        if (kind == WorshipKind.MATINS && eveningMatins != (start.hour >= 12)) return false
        return ScheduleTime.instant(day, start, zone) != null
    }

    fun observation() = ReadingObservation(parishId, LocalDate.parse(date), kind, time?.let(LocalTime::parse),
        eveningMatins = eveningMatins.takeIf { kind == WorshipKind.MATINS })
}

/** Timed liturgies use the original timer slot, so old installations and the guide share one value. */
class PersonalReadings(private val preferences: SharedPreferences) {
    private val starts = UserServiceStartStore(preferences)
    private val gson = Gson()

    private fun extras(): List<PersonalReading>? = runCatching {
        val json = preferences.getString(KEY, null) ?: return emptyList()
        require(json.length <= UserServiceStartCodec.MAX_JSON_CHARS)
        val rows = gson.fromJson(json, Array<PersonalReading>::class.java).toList()
        require(rows.size <= UserServiceStartCodec.MAX_RECORDS)
        require(rows.distinctBy { it.parishId to it.date }.size == rows.size)
        require(rows.all { row ->
            row.parishId.isNotBlank() && row.kind in WorshipKind.entries && ScheduleTime.date(row.date) != null &&
                (row.time == null || ScheduleTime.manualTime(row.time) != null)
        })
        rows
    }.getOrNull()

    fun all(): List<PersonalReading> {
        val legacy = starts.records().map { PersonalReading(it.parishId, it.date, WorshipKind.LITURGY, it.time) }
        return (legacy + extras().orEmpty()).distinctBy { it.parishId to it.date }
    }

    fun replace(parish: Parish, date: LocalDate, selection: PersonalReading?): Boolean = synchronized(preferences) {
        if (selection != null && (!selection.validFor(parish) || selection.date != date.toString())) return false
        val remaining = extras()?.filterNot { it.parishId == parish.id && it.date == date.toString() } ?: return false
        val timed = starts.records().filterNot { it.parishId == parish.id && it.date == date.toString() }
        val timer = selection?.takeIf { it.kind == WorshipKind.LITURGY && it.time != null }?.let {
            UserServiceStart(it.parishId, it.date, requireNotNull(it.time))
        }
        val others = if (selection != null && timer == null) remaining + selection else remaining
        if (others.size > UserServiceStartCodec.MAX_RECORDS) return false
        val json = gson.toJson(others)
        if (json.length > UserServiceStartCodec.MAX_JSON_CHARS) return false
        val values = runCatching { UserServiceStartCodec.encode(timed + listOfNotNull(timer)) }.getOrNull() ?: return false
        SinglePreferenceCommit.write(preferences, mapOf(KEY to json, UserServiceStartStore.RECORDS_KEY to values))
    }

    private companion object { const val KEY = "personal_reading_choices_v1" }
}

/** Accept a phone number pad's 930 and 0930 as well as a pasted 09:30. */
internal fun personalReadingTime(input: String): String? {
    val digits = input.trim()
    val formatted = when {
        digits.matches(Regex("[0-9]{3,4}")) -> digits.dropLast(2).padStart(2, '0') + ":" + digits.takeLast(2)
        digits.matches(Regex("[0-9]:[0-9]{2}")) -> "0" + digits
        else -> digits
    }
    return formatted.takeIf { ScheduleTime.manualTime(it) != null }
}
