package ru.liturgyguide.service

import ru.liturgyguide.model.Parish
import ru.liturgyguide.model.ParishService
import ru.liturgyguide.model.ServiceBookKey
import ru.liturgyguide.model.WorshipKind
import ru.liturgyguide.model.WorshipKind.*
import ru.liturgyguide.service.book.BookPartSetKind
import ru.liturgyguide.service.book.PatronalDateRule
import ru.liturgyguide.service.book.PatronalDates
import ru.liturgyguide.service.book.ServiceBookSelection
import ru.liturgyguide.service.schedule.RegularScheduleOccurrence
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/** Evidence for ranking only. Opening a suggested book must never create a record. */
data class ReadingObservation(
    val parishId: String, val date: LocalDate, val kind: WorshipKind, val time: LocalTime? = null,
    val eveningMatins: Boolean? = null,
    val source: ServiceStartSource = ServiceStartSource.USER,
    val individualStart: Boolean = true
)

enum class ReadingClue(val label: String) {
    COMMUNION("Люди подходят к Чаше"),
    CHERUBIC("Поют «Иже Херувимы»"),
    BEFORE_LITURGY("Читают часы перед литургией"),
    THIRD_PSALM("«Услыши, Господи, правду мою…»"),
    SIXTH_PSALM("«Боже, во имя Твое спаси мя…»"),
    OPENING("«Благословенно Царство…», затем просят о мире"),
    EVENING_PRAYER("Объявили вечернее богослужение"),
    SIX_PSALMS("Читают шесть псалмов подряд"),
    QUIET_LIGHT("Звучит «Свете тихий…»"),
    CREED("Многие поют «Верую во единаго Бога…»"),
    LITTLE_ENTRANCE("Несут книгу и поют «Приидите, поклонимся…»"),
    GREAT_ENTRANCE("Несут Чашу и поминают людей"),
    GOSPEL("После чтеца и «Аллилуия» читают Евангелие"),
    LORDS_PRAYER("После «Верую» и «Тебе поем» поют «Отче наш»"),
    MATINS_GOSPEL("После чтения люди целуют книгу"),
    VESPERS_PRAYER("После «Ныне отпущаеши» слышно «Отче наш»")
}

data class ReadingSuggestion(
    val kind: WorshipKind,
    val key: ServiceBookKey,
    val reason: String,
    /** Only an unambiguous personal start entered for this particular building and civil date. */
    val observedTime: LocalTime?,
    val timeNote: String?,
    /** False for books offered only for manual selection, without evidence for this service. */
    val hasBasis: Boolean = true
)

/** Ranks books to choose from. Does not manufacture occurrences, notifications or playback positions. */
object ServiceReadingSuggestions {
    private const val HISTORY_WEEKS = 8
    private const val NEARBY_SECONDS = 30 * 60
    private val dateFormat = DateTimeFormatter.ofPattern("dd.MM.yyyy")
    private val monasteryWord = Regex("(?iu)\\b(?:монастыр[а-яё]*|обитель|обители|лавра|лавры)\\b")
    private val chapelWord = Regex("(?iu)\\bчасовн[а-яё]*\\b")
    private data class Option(
        val kind: WorshipKind, val reason: String, val priorTimeNote: String? = null,
        val hasBasis: Boolean = true, val eveningMatins: Boolean? = null
    )
    // Fixed dates in the app's Russian Orthodox calendar are Julian; the civil offset changes over the centuries.
    private val greatFeasts = mapOf(
        PatronalDateRule.FixedJulian(12, 25) to "Рождество Христово",
        PatronalDateRule.FixedJulian(1, 6) to "Крещение Господне",
        PatronalDateRule.FixedJulian(2, 2) to "Сретение Господне",
        PatronalDateRule.FixedJulian(3, 25) to "Благовещение",
        PatronalDateRule.FixedJulian(8, 6) to "Преображение Господне",
        PatronalDateRule.FixedJulian(8, 15) to "Успение Богородицы",
        PatronalDateRule.FixedJulian(9, 8) to "Рождество Богородицы",
        PatronalDateRule.FixedJulian(9, 14) to "Воздвижение Креста Господня",
        PatronalDateRule.FixedJulian(11, 21) to "Введение во храм Богородицы",
        PatronalDateRule.PaschaOffset(-7) to "Вход Господень в Иерусалим",
        PatronalDateRule.PaschaOffset(0) to "Пасха",
        PatronalDateRule.PaschaOffset(39) to "Вознесение Господне",
        PatronalDateRule.PaschaOffset(49) to "Пятидесятница"
    )

    private fun feastName(date: LocalDate): String? = greatFeasts.entries.firstOrNull { (rule, _) ->
        date in PatronalDates.candidates(rule, date.year)
    }?.value

    internal fun isGreatFeast(date: LocalDate): Boolean = feastName(date) != null

    /** A weekly routine is poor evidence during a change of order or on the eve of a major feast. */
    internal fun mayUseWeeklySchedule(date: LocalDate): Boolean =
        date.year in PatronalDates.FIRST_YEAR..PatronalDates.LAST_YEAR &&
            !isGreatFeast(date) && !isGreatFeast(date.plusDays(1)) && !lentenWeekday(date) && !specialOrder(date)

    private fun publishedObservations(
        parish: Parish, day: LocalDate, service: ParishService, zone: ZoneId
    ): List<ReadingObservation> {
        val start = ScheduleTime.publishedTime(service.time) ?: return emptyList()
        if (ScheduleTime.instant(day, start, zone) == null) return emptyList()
        val route = ServiceBookSelection.resolve(service, parish) ?: return emptyList()
        val journey = route.journeyContext
        val kinds = when (journey?.effectivePartSet) {
            null -> listOf(route.activeKey.worship)
            BookPartSetKind.HOURS_LITURGY_TEXTS, BookPartSetKind.PUBLISHED_ORDER -> journey.parts.map { it.worship }
            else -> emptyList()
        }
        // A series' start can indicate its part of the day, never the start of each individual text.
        return kinds.map { ReadingObservation(parish.id, day, it, start,
            source = ServiceStartSource.PUBLISHED, individualStart = journey == null) }
    }

    fun rank(
        parish: Parish, now: Instant, date: LocalDate, history: List<ReadingObservation> = emptyList(),
        clue: ReadingClue? = null, feastDates: Set<LocalDate> = emptySet(), time: LocalTime? = null,
        regular: List<RegularScheduleOccurrence> = emptyList(),
        // The caller supplies only verified rows for this building and source, never projected rules.
        previousPublications: List<ParishService> = emptyList()
    ): List<ReadingSuggestion> {
        if (date.year !in PatronalDates.FIRST_YEAR..PatronalDates.LAST_YEAR) return emptyList()
        val zone = runCatching { ZoneId.of(parish.timezone) }.getOrNull()
        val localNow = zone?.let { now.atZone(it) }
        val reference = time ?: localNow?.takeIf { it.toLocalDate() == date }?.toLocalTime()
        if (clue != null) return books(parish, date, reference, clueChoices(clue))
        if (time != null && (zone == null || ScheduleTime.instant(date, time, zone) == null)) return emptyList()
        val localHistory = history.filter { entry ->
            entry.parishId == parish.id && (entry.time == null ||
                (zone != null && ScheduleTime.instant(entry.date, entry.time, zone) != null))
        }
        val onDate = localHistory.filter { it.date == date && it.source == ServiceStartSource.USER &&
            it.individualStart && it.fits(reference, time != null, sameDay = true) }
        val personal = onDate.sortedWith(compareBy<ReadingObservation> { it.distance(reference) }
            .thenBy { it.kind.ordinal }).map { entry ->
            Option(entry.kind, "Вы выбрали эту службу на ${date.format(dateFormat)}.", eveningMatins = entry.matinsPeriod())
        }
        if (reference != null && zone != null) matchingStart(parish, date, reference, time != null, regular, feastDates, zone)?.let {
            return books(parish, date, reference, it)
        }
        val past = if (zone != null && localNow != null)
            earlierChoices(parish, date, localNow.toLocalDate(), reference, time != null, localHistory, feastDates, zone, previousPublications)
        else emptyList()
        return books(parish, date, reference, personal + past + calendarChoices(parish, date, phase(reference), feastDates), onDate)
    }

    /** A typed start requires an exact match. For "I don't know" consider recent rows only,
     * using the same two-hour look-back as ArrivalSchedule. Neither path sets a personal timer. */
    private fun matchingStart(
        parish: Parish, date: LocalDate, reference: LocalTime, explicit: Boolean,
        regular: List<RegularScheduleOccurrence>, feastDates: Set<LocalDate>, zone: ZoneId
    ): List<Option>? {
        val dated = PublishedSchedule.forDate(parish, date)
        val entries = when {
            dated.isNotEmpty() -> dated.mapNotNull { row -> ScheduleTime.publishedTime(row.time)?.let { it to row.title } }
            regular.isNotEmpty() && date !in feastDates && date.plusDays(1) !in feastDates && mayUseWeeklySchedule(date) ->
                regular.filter { it.date == date }.map { it.time to it.title }
            else -> emptyList()
        }
        val time = entries.map { it.first }.filter { start ->
            ScheduleTime.instant(date, start, zone) != null && if (explicit) start == reference
                else reference.toSecondOfDay() - start.toSecondOfDay() in 0..7200
        }.maxOrNull() ?: return null
        val reason = if (dated.isNotEmpty()) "В расписании храма на ${date.format(dateFormat)} эта служба указана в $time."
            else "Обычно в этом храме в $time. На выбранную дату время не подтверждено."
        // null means no evidence. An empty result means the source explicitly names something
        // without an independent start. Never turn confession or a group into a timed liturgy.
        return entries.filter { it.first == time }.flatMap { (_, title) ->
            if (explicit && (ServiceBookSelection.readingScope(title) != null ||
                    ServiceBookSelection.isCombinedEvening(title))) return@flatMap emptyList()
            val row = ParishService(date.toString(), time.toString(), title, "service_block")
            publishedObservations(parish, date, row, zone).map { record ->
                val note = if (record.individualStart) reason
                    else "Эта часть входит в общую службу. Время её начала отдельно не указано."
                Option(record.kind, note, eveningMatins = record.matinsPeriod())
            }
        }
    }

    private fun ReadingObservation.matinsPeriod(): Boolean? =
        if (kind == MATINS) time?.let { it.hour >= 12 } ?: eveningMatins else null

    private fun ReadingObservation.distance(reference: LocalTime?): Int =
        if (reference == null || time == null || !individualStart) Int.MAX_VALUE
        else abs(reference.toSecondOfDay() - time.toSecondOfDay())

    private fun ReadingObservation.fits(reference: LocalTime?, explicit: Boolean, sameDay: Boolean = false): Boolean {
        if (reference == null) return true
        if (kind == MATINS && matinsPeriod()?.let { it != (reference.hour >= 12) } == true) return false
        if (explicit) return distance(reference) <= NEARBY_SECONDS
        // Do not lose a repeated 06:55 start just because the clock now reads 07:05.
        if (time != null) {
            val elapsed = reference.toSecondOfDay() - time.toSecondOfDay()
            return elapsed in -NEARBY_SECONDS..NEARBY_SECONDS ||
                ((sameDay || elapsed in 0..7200) && phase(time) == phase(reference))
        }
        return when (kind) {
            VIGIL, VESPERS -> phase(reference) == Phase.EVENING
            MATINS -> if (matinsPeriod() == true) phase(reference) == Phase.EVENING
                else phase(reference) in setOf(Phase.EARLY, Phase.MORNING)
            LITURGY, HOUR1, HOUR3, HOUR6 -> phase(reference) in setOf(Phase.EARLY, Phase.MORNING)
            HOUR9 -> false
        }
    }

    private fun books(
        parish: Parish?, date: LocalDate, reference: LocalTime?, choices: List<Option>,
        onDate: List<ReadingObservation> = emptyList()
    ): List<ReadingSuggestion> {
        val suggestions = mutableListOf<ReadingSuggestion>()
        for (option in choices.distinctBy { it.kind }) {
            val starts = onDate.filter { it.kind == option.kind }.mapNotNull { it.time }.distinct().sorted()
            val eveningMatins = option.eveningMatins ?: reference?.let { it.hour >= 12 }
            val alternatives = when {
                option.kind != MATINS -> listOf(false)
                eveningMatins != null -> listOf(eveningMatins)
                else -> listOf(false, true)
            }
            // Never drop just one of the two plausible matins dates to fill the final slot.
            if (alternatives.size > 3 - suggestions.size) continue
            for (evening in alternatives) {
                val key = ServiceBookSelection.forCivilDate(date, option.kind, parish, eveningMatins = evening)
                if (!key.isValid()) continue
                val matchingStarts = starts.filter { option.kind != MATINS || (it.hour >= 12) == evening }
                val timeNote = if (matchingStarts.isNotEmpty())
                    "Вы указали на ${date.format(dateFormat)} время ${matchingStarts.joinToString(", ")}."
                else option.priorTimeNote
                val suffix = if (alternatives.size == 1) "" else if (evening) " Для вечерней утрени." else " Для утренней службы."
                suggestions += ReadingSuggestion(option.kind, key, option.reason + suffix, matchingStarts.singleOrNull(), timeNote, option.hasBasis)
            }
            if (suggestions.size == 3) break
        }
        return suggestions
    }

    /** No church or account is required. Never persist a synthetic parish or a start. */
    internal fun forVisitor(date: LocalDate, time: LocalTime): List<ReadingSuggestion> {
        if (date.year !in PatronalDates.FIRST_YEAR..PatronalDates.LAST_YEAR) return emptyList()
        return books(null, date, time, calendarChoices(null, date, phase(time), emptySet()))
    }

    internal fun recognize(clue: ReadingClue, date: LocalDate, localTime: LocalTime): List<ReadingSuggestion> {
        if (date.year !in PatronalDates.FIRST_YEAR..PatronalDates.LAST_YEAR) return emptyList()
        return books(null, date, localTime, clueChoices(clue))
    }

    /** Prioritise likely cues but keep every answer available, including ones contradicting the forecast. */
    internal fun cluesFor(options: List<ReadingSuggestion>): List<ReadingClue> {
        val first = options.firstOrNull { it.hasBasis }?.kind
        val likely = when (first) {
            VIGIL, VESPERS -> listOf(ReadingClue.QUIET_LIGHT, ReadingClue.SIX_PSALMS, ReadingClue.EVENING_PRAYER)
            MATINS, HOUR1 -> listOf(ReadingClue.SIX_PSALMS, ReadingClue.QUIET_LIGHT, ReadingClue.BEFORE_LITURGY)
            HOUR3, HOUR6 -> listOf(ReadingClue.THIRD_PSALM, ReadingClue.SIXTH_PSALM, ReadingClue.OPENING)
            LITURGY -> listOf(ReadingClue.COMMUNION, ReadingClue.CHERUBIC, ReadingClue.CREED)
            HOUR9, null -> emptyList()
        }
        return (likely + ReadingClue.entries).distinct()
    }

    private fun clueChoices(clue: ReadingClue): List<Option> = when (clue) {
        ReadingClue.LITTLE_ENTRANCE -> listOf(Option(LITURGY, "Это называют малым входом. Евангелие вносят в алтарь. Читать из книги будут чуть позже."))
        ReadingClue.GREAT_ENTRANCE -> listOf(Option(LITURGY, "Хлеб и вино переносят в алтарь. Приглашение подойти к Чаше прозвучит позднее."))
        ReadingClue.GOSPEL -> listOf(Option(LITURGY, "Сначала читают о первых христианах. После пения «Аллилуия» слушают Евангелие о жизни и словах Христа."))
        ReadingClue.LORDS_PRAYER -> listOf(Option(LITURGY, "Похоже, литургия подходит к Причащению. В молитве «Отче наш» мы просим о хлебе и прощении и сами обещаем прощать."))
        ReadingClue.VESPERS_PRAYER -> listOf(Option(VESPERS, "Похоже, вечерня подходит к концу. В молитве «Отче наш» мы просим о хлебе и о прощении."))
        ReadingClue.MATINS_GOSPEL -> listOf(Option(MATINS, "После чтения люди целуют книгу в знак любви ко Христу. Утреню часто служат накануне вечером."))
        ReadingClue.COMMUNION -> listOf(Option(LITURGY, "К Чаше подходят те, кто готовился к Причащению. Если вы не причащаетесь, можно остаться на месте и молиться вместе со всеми."))
        ReadingClue.CHERUBIC -> listOf(Option(LITURGY, "Слова «Иже Херувимы…» зовут на время отложить повседневные заботы и сосредоточиться на молитве."))
        ReadingClue.CREED -> listOf(Option(LITURGY, "Хотя поют все вместе, каждый говорит «верую» от себя. Так христиане рассказывают о своей вере."))
        ReadingClue.QUIET_LIGHT -> listOf(Option(VESPERS, "Это песнопение вечерни. На закате в нём обращаются ко Христу как к свету."))
        ReadingClue.THIRD_PSALM -> listOf(Option(HOUR3, "Похоже, сейчас читают третий час. Это короткая служба, на которой просят Бога услышать молитву. За ней часто читают шестой час."))
        ReadingClue.SIXTH_PSALM -> listOf(Option(HOUR6, "Похоже, сейчас читают шестой час. В этой молитве человек просит Бога защитить его. Дальше может начаться литургия."))
        ReadingClue.OPENING -> listOf(Option(LITURGY, "Возможно, началась литургия. Все вместе молятся о мире и о тех, кому нужна помощь. Хор отвечает на каждую просьбу."))
        ReadingClue.BEFORE_LITURGY -> listOf(Option(HOUR3, "Перед литургией часто читают две короткие службы. Сначала третий час. Прислушайтесь, слышно ли «Услыши, Господи, правду мою…»."),
            Option(HOUR6, "Если слышно «Боже, во имя Твое спаси мя…», скорее всего, уже читают шестой час."))
        ReadingClue.EVENING_PRAYER -> listOf(Option(VESPERS, "Вечернее богослужение может начаться с вечерни."),
            Option(MATINS, "Утреню тоже могут служить вечером.", eveningMatins = true))
        ReadingClue.SIX_PSALMS -> listOf(Option(MATINS, "Один человек читает шесть псалмов о боли и надежде на Божию помощь. Их слушают в тишине."))
    }

    private enum class Phase { EARLY, MORNING, DAY, EVENING, NIGHT }
    private fun phase(time: LocalTime?): Phase? = when (time?.hour) {
        null -> null
        in 4..6 -> Phase.EARLY
        in 7..11 -> Phase.MORNING
        in 12..15 -> Phase.DAY
        in 16..21 -> Phase.EVENING
        else -> Phase.NIGHT
    }

    // A series can give a clue about its *opening* without an independent start for any part.
    // Only earlier, verified publications are eligible. No attempt to time the transition.
    private fun recurringOpening(
        reference: LocalTime?, zone: ZoneId, previous: Map<LocalDate, List<ParishService>>
    ): Option? {
        if (reference == null || reference.hour !in 4..11 || previous.isEmpty()) return null
        val samples = previous.keys.sortedDescending().mapNotNull { day ->
            val rows = previous.getValue(day).filter {
                val time = ScheduleTime.publishedTime(it.time) ?: return@filter false
                time.hour in 4..11 && abs(reference.toSecondOfDay() - time.toSecondOfDay()) <= NEARBY_SECONDS &&
                    ScheduleTime.instant(day, time, zone) != null
            }
            if (rows.isEmpty()) null else day to rows.singleOrNull()
        }.take(3)
        if (samples.size < 2) return null
        val openings = samples.map { (_, row) ->
            MorningSequence.parse(row?.title ?: return null)?.first ?: return null
        }.distinct()
        val kind = openings.singleOrNull() ?: return null
        val days = samples.take(2).joinToString(" и ") { it.first.format(dateFormat) }
        val cue = if (kind == HOUR3) "перед литургией были указаны часы. Их обычно начинают с третьего часа."
            else "перед литургией была указана утреня. В начале один человек читает шесть псалмов."
        return Option(kind, "В расписании храма за $days $cue Порядок мог измениться.", eveningMatins = false)
    }

    private fun earlierChoices(
        parish: Parish, date: LocalDate, today: LocalDate, reference: LocalTime?, explicit: Boolean,
        history: List<ReadingObservation>, feastDates: Set<LocalDate>, zone: ZoneId, previousPublications: List<ParishService>
    ): List<Option> {
        if (history.isEmpty() && previousPublications.isEmpty() && parish.schedule.isEmpty()) return emptyList()
        fun specialDay(day: LocalDate): Boolean {
            val tomorrow = day.plusDays(1)
            return day in feastDates || isGreatFeast(day) || specialOrder(day) ||
                (reference == null || phase(reference) == Phase.EVENING) &&
                    (tomorrow in feastDates || isGreatFeast(tomorrow))
        }
        if (specialDay(date)) return emptyList()
        val inLent = lentenWeekday(date)
        val dates = (1..HISTORY_WEEKS).map { date.minusWeeks(it.toLong()) }.filter {
            it < today && it.year in PatronalDates.FIRST_YEAR..PatronalDates.LAST_YEAR &&
                !specialDay(it) && inLent == lentenWeekday(it)
        }.toSet()
        // A verified publication replaces its whole day. Merging old rows back in would
        // resurrect removed services. Use the same evidence for individual and grouped texts.
        val refreshed = previousPublications.groupBy { it.date }
        val previous = dates.associateWith { day ->
            val rows = refreshed[day.toString()] ?: if (parish.scheduleKnownPartial) emptyList()
                else PublishedSchedule.forDate(parish, day)
            rows.distinct()
        }.filterValues { it.isNotEmpty() }
        val published = previous.flatMap { (day, rows) ->
            rows.flatMap { publishedObservations(parish, day, it, zone) }
        }
        val byKind = (history.filter { it.date in dates } + published).filter { it.fits(reference, explicit) }
            .groupBy { it.kind }.mapValues { (kind, entries) ->
                // Morning and evening matins point to different liturgical dates. A single
                // observation of each is not a pattern. Two competing patterns need a clock.
                if (kind != MATINS || reference != null) entries
                else entries.filter { it.matinsPeriod() != null }.groupBy { it.matinsPeriod() }
                    .values.filter { group -> group.map { it.date }.distinct().size >= 2 }.singleOrNull().orEmpty()
            }
        // Count distinct dates, not rows. When a visitor knows the start, two nearby starts
        // are stronger evidence than many services hours away in the same broad period.
        data class Pattern(val kind: WorshipKind, val dates: List<LocalDate>, val nearby: Int, val distance: Int)
        val patterns = byKind.mapNotNull { (kind, entries) ->
            val days = entries.groupBy { it.date }
            if (days.size < 2) return@mapNotNull null
            val closest = days.values.map { rows -> rows.minOf { it.distance(reference) } }.sorted()
            Pattern(kind, days.keys.sortedDescending(), closest.count { it <= NEARBY_SECONDS }, closest[1])
        }.sortedWith(compareByDescending<Pattern> { it.nearby }
            .thenBy { it.distance }.thenByDescending { it.dates.size }
            .thenByDescending { it.dates.first() }.thenBy { it.kind.ordinal })
            .map { pattern ->
                val records = byKind.getValue(pattern.kind)
                val previousTime = records.takeIf { rows -> rows.all { it.individualStart && it.time != null } }
                    ?.map { it.time }?.distinct()?.singleOrNull()
                val personalOnly = records.all { it.source == ServiceStartSource.USER }
                val note = previousTime?.let {
                    val examples = pattern.dates.take(2).joinToString(" и ") { it.format(dateFormat) }
                    val earlierTime = if (personalOnly) "Вы указывали $it для $examples." else "В записях за $examples было $it."
                    "$earlierTime Время на выбранную дату неизвестно."
                }
                val reason = if (personalOnly) "В этот день недели вы указывали такую службу в этом храме."
                    else "В этот день недели такая служба уже встречалась в расписании храма."
                Option(pattern.kind, reason, note, eveningMatins = records.map { it.matinsPeriod() }.distinct().singleOrNull())
            }
        // Preserve independent observations and explicit starts. Do not rank the first part
        // by enum order when all matching evidence actually refers to a whole series.
        if (explicit || patterns.any { option -> byKind[option.kind].orEmpty().any { it.individualStart } }) return patterns
        val opening = recurringOpening(reference, zone, previous) ?: return patterns
        return listOf(opening) + patterns
    }

    private fun specialOrder(date: LocalDate): Boolean {
        val pascha = PatronalDates.orthodoxPascha(date.year)
        // Holy and Bright Weeks, aliturgical days of Cheesefare Week, and transferred Royal Hours.
        if (date in pascha.minusDays(6)..pascha.plusDays(6) || date == pascha.minusDays(53) || date == pascha.minusDays(51)) return true
        if (date.dayOfWeek != DayOfWeek.FRIDAY) return false
        return (2L..3L).any { offset ->
            val day = date.plusDays(offset)
            royalFeasts.any { day in PatronalDates.candidates(it, day.year) }
        }
    }

    private val royalFeasts = listOf(PatronalDateRule.FixedJulian(12, 25), PatronalDateRule.FixedJulian(1, 6))

    private fun lentenWeekday(date: LocalDate): Boolean {
        val pascha = PatronalDates.orthodoxPascha(date.year)
        return date >= pascha.minusDays(48) && date < pascha && date.dayOfWeek.value <= DayOfWeek.FRIDAY.value
    }

    private fun calendarChoices(parish: Parish?, date: LocalDate, phase: Phase?, feastDates: Set<LocalDate>): List<Option> {
        val generic = "Выберите текст, если узнали службу."
        val genericChoices = listOf(LITURGY, VESPERS, MATINS).map { Option(it, generic, hasBasis = false) }
        if (chapelWord.containsMatchIn(parish?.name.orEmpty()) || phase == Phase.NIGHT) return genericChoices
        val pascha = PatronalDates.orthodoxPascha(date.year)
        val sunday = date.dayOfWeek == DayOfWeek.SUNDAY
        val saturday = date.dayOfWeek == DayOfWeek.SATURDAY
        val name = feastName(date)
        val feast = date in feastDates || name != null
        val tomorrow = date.plusDays(1)
        val nextFeast = feastName(tomorrow)
        val eve = tomorrow in feastDates || nextFeast != null
        val lentWeekday = !feast && lentenWeekday(date)
        val earlyMonastery = phase == Phase.EARLY && monasteryWord.containsMatchIn(parish?.name.orEmpty())
        if (specialOrder(date)) {
            if (date in pascha..pascha.plusDays(6) && (phase == Phase.MORNING || phase == null)) {
                val reason = if (date == pascha) "Пасха. В разных храмах литургию служат ночью или утром."
                    else "Светлая седмица. В эти дни служат пасхальную литургию."
                return listOf(Option(LITURGY, reason))
            }
            return genericChoices.map { it.copy(reason = "В этот день особый порядок службы. Подберите текст по тому, что слышите.") }
        }
        val primary = when {
            earlyMonastery -> listOf(Option(MATINS, "Рано утром в монастыре могут служить утреню."),
                Option(HOUR1, "После утрени могут читать первый час."))
            phase == Phase.EVENING || phase == null && (saturday || eve) -> {
                val evening = Option(VESPERS, "Вечером в храме благодарят за прошедший день. Можно услышать песнопение «Свете тихий».")
                val matins = Option(MATINS, "Вечером также могут служить утреню.", eveningMatins = true)
                // Paschal night has its own order. A Saturday alone cannot identify its service.
                if ((saturday || eve) && date.plusDays(1) != pascha)
                    listOf(Option(VIGIL, if (saturday) "В субботу вечером часто соединяют вечерню и утреню. Так начинается празднование воскресенья."
                        else if (nextFeast != null) "На следующий день — $nextFeast. Накануне могут служить всенощное бдение."
                        else "На следующий день отмечен праздник. Возможный вечерний текст — всенощное бдение."), evening, matins)
                else listOf(evening, matins)
            }
            phase == Phase.DAY -> emptyList()
            lentWeekday -> listOf(Option(HOUR3, "В будни Великого поста часто читают часы."),
                Option(HOUR6, "Если третий час уже прочитан, можно выбрать шестой."))
            sunday || feast -> listOf(Option(LITURGY, if (name != null) "В календаре Русской Церкви — $name. Можно выбрать текст литургии."
                else if (sunday) "Воскресным утром в храме собираются для общей молитвы и причащения."
                else "На выбранную дату отмечен праздник. Можно выбрать текст литургии."),
                Option(HOUR3, "Перед литургией могут читать третий час."))
            phase == Phase.EARLY || phase == Phase.MORNING -> listOf(Option(LITURGY, "На утренней литургии читают Евангелие и причащаются."),
                Option(HOUR3, "Перед литургией могут читать третий час."))
            else -> emptyList()
        }
        // Matins is a plausible morning reading as well as an evening one. The civil
        // time distinguishes their book dates. An unknown time does not select one.
        val morningAlternative = if (phase in setOf(Phase.EARLY, Phase.MORNING))
            listOf(Option(MATINS, "В начале утрени читают шесть псалмов."))
            else emptyList()
        return primary + morningAlternative + genericChoices
    }
}
