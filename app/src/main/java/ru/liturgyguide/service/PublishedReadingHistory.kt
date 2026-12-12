package ru.liturgyguide.service

import com.google.gson.Gson
import ru.liturgyguide.model.Parish
import ru.liturgyguide.model.ParishService
import ru.liturgyguide.service.schedule.*
import java.time.Instant
import java.time.ZoneId

/**
 * Evidence for ranking books only. Never merged into Parish.schedule, reminders or timers.
 * The URL of a monthly PDF may rotate. The selected building and publisher must not.
 */
internal object PublishedReadingHistory {
    private const val LIMIT = 256
    private const val MAX_CHARS = 192_000
    private val gson = Gson()
    private data class Snapshot(val owner: String, val publisher: String, val revision: Int, val rows: List<ParishService>)
    data class Result(val encoded: String? = null, val previous: List<ParishService> = emptyList())

    fun update(parish: Parish, state: InternetScheduleState, now: Instant, stored: String?): Result {
        if (state.parishId != parish.id || state.publicationRejected || state.sourceHasWithdrawals ||
            state.sourceNeedsVerification || state.sourceChangeBlock != ScheduleSourceChangeBlock.NONE) return Result()
        val zone = runCatching { ZoneId.of(parish.timezone) }.getOrNull() ?: return Result()
        val today = now.atZone(zone).toLocalDate()
        val firstDay = today.minusWeeks(8)
        val owner = ScheduleEntityIdentity.fingerprint(parish)
        val publisher = ScheduleUrl.publicSource(state.website) ?: return Result()
        if (publisher != ScheduleUrl.publicSource(parish.website) &&
            state.siteBinding?.validFor(parish, publisher, state.siteEvidenceUrl) != true) return Result()
        val publication = state.publication
        if (publication != null && (!publication.hasCurrentParserRevision || publication.parishId != parish.id ||
            publication.timezone != parish.timezone || publisher != publication.website ||
            state.sourceUrl != publication.sourceUrl || !ScheduleDocumentLinks.sameSite(publisher, publication.sourceUrl))) return Result()
        val revision = SchedulePublication.CURRENT_PARSER_REVISION
        fun valid(row: ParishService): Boolean {
            val date = ScheduleTime.date(row.date) ?: return false
            val start = ScheduleTime.publishedTime(row.time) ?: return false
            return date in firstDay..today && row.title.isNotBlank() && row.title.length <= 280 &&
                row.kind.length <= 48 && row.title.none(Char::isISOControl) && ScheduleTime.instant(date, start, zone) != null
        }
        val old = runCatching {
            val data = stored?.takeIf { it.length <= MAX_CHARS } ?: return@runCatching emptyList()
            val snapshot = gson.fromJson(data, Snapshot::class.java)
            require(snapshot.owner == owner && snapshot.publisher == publisher && snapshot.revision == revision)
            require(snapshot.rows.size <= LIMIT)
            snapshot.rows.filter(::valid)
        }.getOrDefault(emptyList())
        // Keep only dates already reached. A scheduled future occurrence is never an observation.
        // On a successful refresh a day is replaced in full, including a removed second service.
        val accepted = publication?.takeIf {
            !it.yearInferred && !it.knownPartial && state.status == InternetScheduleStatus.READY &&
                runCatching { Instant.parse(it.fetchedAt) <= now }.getOrDefault(false)
        }
        val incoming = accepted?.events.orEmpty().map { ParishService(it.date, it.time, it.title, it.kind) }
            .filter(::valid)
        val replaced = incoming.mapTo(mutableSetOf()) { it.date }
        if (accepted?.isFresh(now) == true) replaced += today.toString()
        val rows = (old.filterNot { it.date in replaced } + incoming).distinct()
            .sortedWith(compareBy<ParishService> { it.date }.thenBy { it.time }.thenBy { it.title })
        if (rows.isEmpty()) return Result()
        // Drop the oldest *whole* day if the size cap lands in the middle of it.
        val cut = rows.getOrNull(rows.size - LIMIT - 1)?.date
        val kept = if (cut == null) rows else rows.filter { it.date > cut }
        if (kept.isEmpty()) return Result()
        val encoded = gson.toJson(Snapshot(owner, publisher, revision, kept)).takeIf { it.length <= MAX_CHARS }
        return Result(encoded, kept.filter { it.date < today.toString() })
    }
}
