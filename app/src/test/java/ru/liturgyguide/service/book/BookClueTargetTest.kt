package ru.liturgyguide.service.book

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test
import ru.liturgyguide.model.BookBlockKind
import ru.liturgyguide.model.ServiceBook
import ru.liturgyguide.model.ServiceBookKey
import ru.liturgyguide.model.WorshipKind
import ru.liturgyguide.service.ReadingClue

class BookClueTargetTest {
    private fun book(kind: WorshipKind, date: String, churchType: String = "30"): ServiceBook {
        val suffix = if (churchType == "30") "" else "-church$churchType"
        val source = requireNotNull(javaClass.getResource("/book/${kind.queryValue}-$date$suffix.html"))
        return ServiceBookParser().parse(Jsoup.parse(source.readText()), ServiceBookKey(date, kind, churchType), 12345L)
    }

    @Test fun liturgyTargetsPointToDistinctAudiblePrayersInDownloadedBooks() {
        val openings = mapOf(ReadingClue.COMMUNION to "со страхом божиим и верою приступите",
            ReadingClue.CHERUBIC to "иже херувимы тайно образующе",
            ReadingClue.CREED to "верую во единаго бога отца вседержителя",
            ReadingClue.GOSPEL to "премудрость прости услышим святаго евангелия",
            ReadingClue.GREAT_ENTRANCE to "великаго господина и отца нашего",
            ReadingClue.LORDS_PRAYER to "отче наш иже еси на небесех")
        for ((date, churchType) in listOf("2026-04-12" to "30", "2026-11-11" to "30", "2026-11-12" to "30",
            "2026-11-12" to "10", "2026-11-15" to "30")) {
            val edition = book(WorshipKind.LITURGY, date, churchType)
            for ((clue, expected) in openings) {
                val target = requireNotNull(BookClueTarget.find(edition, clue))
                val chapter = edition.chapters.single { it.id == target.chapterId }
                val original = chapter.blocks.single { it.id == target.blockId }
                assertEquals(BookBlockKind.PRAYER, original.kind)
                assertFalse(original.isAltarText)
                assertTrue(BookText.normalized(original.original).startsWith(expected))
                when (clue) {
                    ReadingClue.GOSPEL -> {
                        assertEquals("Чтение Евангелия", chapter.title)
                        assertEquals("Священник", original.speaker)
                        val readings = chapter.blocks.filter { it.kind == BookBlockKind.SCRIPTURE }
                        assertEquals(if (date in listOf("2026-11-11", "2026-11-15")) 2 else 1, readings.size)
                        assertTrue(chapter.blocks.indexOf(original) < chapter.blocks.indexOf(readings.first()))
                    }
                    ReadingClue.GREAT_ENTRANCE -> {
                        assertEquals("Великий вход", chapter.title)
                        assertEquals("Диакон", original.speaker)
                        assertEquals(chapter.blocks.first(), original)
                    }
                    ReadingClue.LORDS_PRAYER -> {
                        assertEquals("Отче наш", chapter.title)
                        assertEquals("Народ", original.speaker)
                    }
                    ReadingClue.CREED -> assertEquals("Символ веры", chapter.title)
                    else -> Unit
                }
            }
            assertNull(BookClueTarget.find(edition, ReadingClue.QUIET_LIGHT))
            assertNull(BookClueTarget.find(edition, ReadingClue.SIX_PSALMS))
            assertNull(BookClueTarget.find(edition, ReadingClue.MATINS_GOSPEL))
            assertNull(BookClueTarget.find(edition, ReadingClue.BEFORE_LITURGY))
            assertNull(BookClueTarget.find(edition, null))
        }
    }

    @Test fun littleEntranceFindsOnlyThePublicEntranceHymnAndSkipsTheSundayDirection() {
        val clue = ReadingClue.LITTLE_ENTRANCE
        for ((date, type) in listOf("2026-11-11" to "30", "2026-11-12" to "30", "2026-11-12" to "10",
            "2026-11-15" to "30")) {
            val edition = book(WorshipKind.LITURGY, date, type)
            val target = requireNotNull(BookClueTarget.find(edition, clue)) { "$date / $type" }
            val chapter = edition.chapters.single { it.id == target.chapterId }
            assertEquals("Малый вход с Евангелием", chapter.title)
            val hymn = chapter.blocks.single { it.id == target.blockId }
            assertFalse(hymn.isAltarText)
            assertEquals(BookBlockKind.PRAYER, hymn.kind)
            assertEquals(if (date == "2026-11-15") "Аще же неделя, певцы поют: " else "",
                hymn.original.take(target.openingStart))
            assertTrue(BookText.normalized(hymn.original.substring(target.openingStart))
                .startsWith("приидите поклонимся и припадем ко христу"))
            assertNotEquals(target.chapterId, requireNotNull(BookClueTarget.find(edition, ReadingClue.GOSPEL)).chapterId)
            val heading = chapter.blocks.single { BookText.normalized(it.original) == "входное" }
            val changed = chapter.copy(blocks = chapter.blocks - heading)
            assertNull(BookClueTarget.find(edition.copy(chapters = edition.chapters - chapter + changed), clue))
            verifyNoGuessing(edition, clue)
        }
        // The Paschal edition has the same chapter and the same call before a different hymn.
        val pascha = book(WorshipKind.LITURGY, "2026-04-12")
        assertTrue(pascha.chapters.any { it.title == "Малый вход с Евангелием" })
        assertNull(BookClueTarget.find(pascha, clue))
        assertNull(BookClueTarget.find(book(WorshipKind.MATINS, "2026-11-15"), clue))
    }

    @Test fun afterTheMatinsGospelOnlyTheSundaySongIsATargetEvenWhenPaschaRepeatsItsWords() {
        val sunday = book(WorshipKind.MATINS, "2026-11-15")
        val target = requireNotNull(BookClueTarget.find(sunday, ReadingClue.MATINS_GOSPEL))
        val chapter = sunday.chapters.single { it.id == target.chapterId }
        assertEquals("Воскресная песнь после Евангелия", chapter.title)
        val opening = "воскресение христово видевше"
        assertTrue(BookText.normalized(chapter.blocks.single { it.id == target.blockId }.original).startsWith(opening))
        assertNull(BookClueTarget.find(sunday, ReadingClue.GOSPEL))
        verifyNoGuessing(sunday, ReadingClue.MATINS_GOSPEL)
        val pascha = book(WorshipKind.MATINS, "2026-04-12")
        assertTrue(pascha.blocks.any { BookText.normalized(it.original).startsWith(opening) })
        assertNull(BookClueTarget.find(pascha, ReadingClue.MATINS_GOSPEL))
        assertNull(BookClueTarget.find(book(WorshipKind.MATINS, "2026-11-12"), ReadingClue.MATINS_GOSPEL))
    }

    @Test fun quietLightTargetsThePublicEveningHymnOnWeekdayAndSunday() {
        for (date in listOf("2026-11-12", "2026-11-15")) {
            val vespers = book(WorshipKind.VESPERS, date)
            val target = requireNotNull(BookClueTarget.find(vespers, ReadingClue.QUIET_LIGHT))
            val chapter = vespers.chapters.single { it.id == target.chapterId }
            assertEquals("Вечерняя песнь Сыну Божию", chapter.title)
            val hymn = chapter.blocks.single { it.id == target.blockId }
            assertEquals(BookBlockKind.PRAYER, hymn.kind)
            assertFalse(hymn.isAltarText)
            assertTrue(BookText.normalized(hymn.original).startsWith("свете тихий святыя славы"))
            assertNull(BookClueTarget.find(vespers, ReadingClue.CREED))
            assertNull(BookClueTarget.find(vespers, ReadingClue.EVENING_PRAYER))
        }
    }

    @Test fun matinsTargetsFirstPsalmInSixPsalmsOnWeekdayAndSunday() {
        for (date in listOf("2026-11-12", "2026-11-15")) {
            val matins = book(WorshipKind.MATINS, date)
            val target = requireNotNull(BookClueTarget.find(matins, ReadingClue.SIX_PSALMS))
            val chapter = matins.chapters.single { it.id == target.chapterId }
            assertEquals("Шестопсалмие", chapter.title)
            assertTrue(BookText.normalized(chapter.blocks.single { it.id == target.blockId }.original)
                .startsWith("господи что ся умножиша"))
            assertNull(BookClueTarget.find(matins, ReadingClue.COMMUNION))
        }
        assertNull(BookClueTarget.find(book(WorshipKind.MATINS, "2026-04-12"), ReadingClue.SIX_PSALMS))
    }

    @Test fun hoursTargetTheFirstPsalmOnlyWhenItsNumberAndWordsAgree() {
        val third = book(WorshipKind.HOUR3, "2026-11-12")
        val sixth = book(WorshipKind.HOUR6, "2026-11-12")
        for ((edition, clue, number) in listOf(Triple(third, ReadingClue.THIRD_PSALM, 16),
            Triple(sixth, ReadingClue.SIXTH_PSALM, 53))) {
            val target = requireNotNull(BookClueTarget.find(edition, clue))
            val chapter = edition.chapters.single { it.id == target.chapterId }
            assertEquals("Псалмы", chapter.title)
            val heading = chapter.blocks.first()
            val body = chapter.blocks[1]
            assertEquals("Псалом $number", heading.original)
            assertEquals(target.blockId, body.id)
            assertFalse(body.isAltarText)
            val words = if (number == 16) "услыши господи правду мою" else "боже во имя твое спаси мя"
            assertTrue(BookText.normalized(body.original).startsWith(words))
            assertNull(BookClueTarget.find(edition, ReadingClue.BEFORE_LITURGY))
            verifyNoGuessing(edition, clue)
            for (wrongHeading in listOf(heading.copy(original = "Псалом 90"), heading.copy(isAltarText = true),
                heading.copy(kind = BookBlockKind.PRAYER))) {
                val altered = chapter.copy(blocks = listOf(wrongHeading) + chapter.blocks.drop(1))
                assertNull(BookClueTarget.find(edition.copy(chapters = edition.chapters - chapter + altered), clue))
            }
        }
        assertNull(BookClueTarget.find(third, ReadingClue.SIXTH_PSALM))
        assertNull(BookClueTarget.find(sixth, ReadingClue.THIRD_PSALM))
    }

    @Test fun missingAmbiguousSilentOrTranslatedEvidenceDoesNotOfferNavigation() {
        val liturgy = book(WorshipKind.LITURGY, "2026-11-12")
        verifyNoGuessing(liturgy, ReadingClue.CHERUBIC)
        verifyNoGuessing(liturgy, ReadingClue.CREED)
        verifyNoGuessing(liturgy, ReadingClue.GOSPEL)
        verifyNoGuessing(liturgy, ReadingClue.GREAT_ENTRANCE)
        verifyNoGuessing(liturgy, ReadingClue.LORDS_PRAYER)
        verifyNoGuessing(book(WorshipKind.VESPERS, "2026-11-12"), ReadingClue.QUIET_LIGHT)
    }

    @Test fun repeatedWordsElsewhereOrAChangedSpeakerCannotStandInForTheLiturgicalMoment() {
        val edition = book(WorshipKind.LITURGY, "2026-11-12")
        for (clue in listOf(ReadingClue.GOSPEL, ReadingClue.LITTLE_ENTRANCE,
            ReadingClue.GREAT_ENTRANCE, ReadingClue.LORDS_PRAYER)) {
            val target = requireNotNull(BookClueTarget.find(edition, clue))
            val chapter = edition.chapters.single { it.id == target.chapterId }
            val prayer = chapter.blocks.single { it.id == target.blockId }
            val otherChapters = edition.chapters - chapter
            assertNull(BookClueTarget.find(edition.copy(chapters = otherChapters), clue))
            val changed = listOf(prayer.copy(speaker = "Хор"), prayer.copy(kind = BookBlockKind.SCRIPTURE),
                prayer.copy(original = prayer.original + " Иные слова."))
            for (replacement in changed) {
                val blocks = chapter.blocks.map { if (it == prayer) replacement else it }
                assertNull(BookClueTarget.find(edition.copy(chapters = otherChapters + chapter.copy(blocks = blocks)), clue))
            }
        }
    }

    private fun verifyNoGuessing(edition: ServiceBook, clue: ReadingClue) {
        val target = requireNotNull(BookClueTarget.find(edition, clue))
        val chapter = edition.chapters.single { it.id == target.chapterId }
        val prayer = chapter.blocks.single { it.id == target.blockId }
        val retained = chapter.blocks.filterNot { it == prayer }
        val alternate = edition.chapters.filterNot { it.id == chapter.id }
        for (blocks in listOf(retained, retained + prayer.copy(isAltarText = true),
            retained + prayer.copy(kind = BookBlockKind.RUBRIC),
            retained + prayer.copy(original = "Да молчит всякая плоть человеча", russian = prayer.original),
            retained + prayer.copy(original = prayer.original.substringBefore(' ')),
            retained + prayer.copy(id = ""),
            retained + prayer.copy(id = alternate.first().blocks.first().id),
            retained + prayer + prayer.copy(id = "repeated-opening"))) {
            assertNull(BookClueTarget.find(edition.copy(chapters = alternate + chapter.copy(blocks = blocks)), clue))
        }
        assertNull(BookClueTarget.find(edition.copy(key = edition.key.copy(worship = WorshipKind.HOUR9)), clue))
        assertNull(BookClueTarget.find(edition.copy(chapters = alternate + chapter.copy(title = "Другая глава")), clue))
        assertNull(BookClueTarget.find(edition.copy(chapters = edition.chapters + chapter.copy(id = "ambiguous")), clue))
    }
}
