package ru.liturgyguide.service.schedule

import com.google.gson.JsonElement
import ru.liturgyguide.model.Parish
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** A projection of a published weekly rule. It is not a dated InternetService. */
data class RegularScheduleOccurrence(
    val date: LocalDate, val time: LocalTime, val title: String, val evidence: String, val sourceUrl: String
)

/** Persist the publisher's words. On read we derive the days, clocks and titles from them again. */
@ConsistentCopyVisibility
data class RegularScheduleSnapshot internal constructor(
    val selectedIdentity: String,
    val timezone: String,
    val website: String,
    val sourceUrl: String,
    val fetchedAt: String,
    val excerpts: List<String>,
    val version: Int = 1
) {
    fun upcoming(now: Instant, limit: Int = 3): List<RegularScheduleOccurrence> {
        if (limit < 1) return emptyList()
        val zone = ZoneId.of(timezone)
        val today = now.atZone(zone).toLocalDate()
        return (0L..7L).asSequence().flatMap { day ->
            forDate(today.plusDays(day), now).asSequence()
        }.filter { event -> !event.date.atTime(event.time).atZone(zone).toInstant().isBefore(now) }
            .take(limit).toList()
    }

    /** For a selected calendar day include its earlier services too, always as projections. */
    fun forDate(date: LocalDate, now: Instant): List<RegularScheduleOccurrence> {
        val checked = Instant.parse(fetchedAt)
        val expiry = checked.plus(Duration.ofDays(7))
        if (now < checked || now > expiry) return emptyList()
        val zone = ZoneId.of(timezone)
        if (date !in checked.atZone(zone).toLocalDate()..expiry.atZone(zone).toLocalDate()) return emptyList()
        return RegularScheduleText.rules(excerpts).filter { date.dayOfWeek.value in it.days }.mapNotNull { rule ->
            val local = date.atTime(rule.time)
            val offset = zone.rules.getValidOffsets(local).singleOrNull() ?: return@mapNotNull null
            if (local.toInstant(offset) > expiry) return@mapNotNull null
            RegularScheduleOccurrence(date, rule.time, rule.title, rule.evidence, sourceUrl)
        }.distinctBy { it.time to RegularScheduleText.comparableTitle(it.title) }.sortedBy { it.time }
    }

    fun agreesWith(other: RegularScheduleSnapshot): Boolean {
        fun signatures(value: RegularScheduleSnapshot) = RegularScheduleText.rules(value.excerpts).map {
            listOf(it.days.joinToString(","), it.time.toString(), RegularScheduleText.comparableTitle(it.title), it.alsoHolidays.toString())
        }.toSet()
        return selectedIdentity == other.selectedIdentity && timezone == other.timezone &&
            signatures(this) == signatures(other)
    }

    companion object {
        internal const val MAX_EXCERPTS = 24
        internal const val MAX_EXCERPT_LENGTH = 480

        /** A damaged optional hint must never invalidate a cached dated publication. */
        fun decode(value: JsonElement?, parish: Parish, website: String): RegularScheduleSnapshot? = runCatching {
            val obj = value?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
            fun field(key: String) = requireNotNull(obj[key]).also {
                require(it.isJsonPrimitive && it.asJsonPrimitive.isString)
            }.asString
            require(obj["version"]?.toString() == "1")
            val identity = field("selectedIdentity").also { require(it == ScheduleEntityIdentity.fingerprint(parish)) }
            val timezone = field("timezone").also { require(it == parish.timezone); ZoneId.of(it) }
            val savedWebsite = field("website").also { require(it == website && ScheduleUrl.publicSource(it) == it) }
            val url = field("sourceUrl").also { require(ScheduleUrl.publicSource(it) == it && ScheduleDocumentLinks.sameSite(savedWebsite, it)) }
            val checked = field("fetchedAt").also {
                // Both endpoints must be representable in the parish's calendar.
                val start = Instant.parse(it)
                start.atZone(ZoneId.of(timezone))
                start.plus(Duration.ofDays(7)).atZone(ZoneId.of(timezone))
            }
            val array = obj.getAsJsonArray("excerpts")
            require(array.size() in 1..MAX_EXCERPTS)
            val excerpts = array.map {
                require(it.isJsonPrimitive && it.asJsonPrimitive.isString)
                it.asString.also { s -> require(s.length in 1..MAX_EXCERPT_LENGTH && !ScheduleVenue.hasUnsafeSharedInput(s)) }
            }
            require(excerpts.all { RegularScheduleText.parse(it).isNotEmpty() } && RegularScheduleText.rules(excerpts).isNotEmpty())
            RegularScheduleSnapshot(identity, timezone, savedWebsite, url, checked, excerpts)
        }.getOrNull()
    }
}
