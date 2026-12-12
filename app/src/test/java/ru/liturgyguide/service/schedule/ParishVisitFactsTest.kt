package ru.liturgyguide.service.schedule

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class ParishVisitFactsTest {
    private val hours = "Храм открыт ежедневно с 7 до 22 часов"
    private val entrance = "Вход в храм открыт напротив парковки м. Садовая"
    private val phone = "Расписание богослужений можно уточнить по телефону храма: 8 (3452) 000-011"
    private fun read(html: String) = ParishVisitFacts.extract(Jsoup.parse(html))

    @Test fun separatesOpeningFromTelephoneHoursAndKeepsTheMetroLandmark() {
        val doc = Jsoup.parse("""
            <h1>Храм святителя Николая</h1>
            <p><b>Храм открыт</b>&nbsp;ежедневно с 7 до 22 часов <a href="/past">(история храма)</a></p>
            <p>Тел. 8 (901) 000-00-12 (с 9.00 до 20.00)</p>
            <p>Храм расположен рядом со станцией метро. $entrance.</p>
            <p>ко входу в храм ведет пандус, а также лестница, оборудованная перилами.
            Социальная служба храма поможет с передвижением.</p>
        """.trimIndent())
        val before = doc.outerHtml()
        val facts = ParishVisitFacts.extract(doc)
        assertEquals(ParishVisitFacts(hours, entrance,
            "Ко входу в храм ведёт пандус, а также лестница, оборудованная перилами"), facts)
        assertEquals(facts, ParishVisitFacts.extract(doc))
        assertEquals(before, doc.outerHtml())
    }

    @Test fun drupalBodyCanHaveAHiddenLabelAndASeparateConfessionFootnote() {
        val contacts = Jsoup.parse("""
            <header><h1>Храм святителя Николая</h1><nav>Приписные храмы</nav></header>
            <div class="field field-name-body field-type-text-with-summary field-label-hidden">
                <div class="field-items"><div class="field-item even">
                    <p><strong>Храм открыт</strong>&nbsp;ежедневно <b>с 7 до 22 часов&nbsp;</b><a>(история храма)</a></p>
                    <p>Телефон храма 8 (901) 000-00-12 (с 9.00 до 20.00)</p>
                    <p>Храм расположен рядом с вестибюлями станции м.&nbsp;Садовая. $entrance.</p>
                    <p>*На время поста, исповедь по будням может ОТМЕНЯТЬСЯ —
                       можно исповедоваться в среду и в субботу вечером в 18.30.</p>
                </div></div>
            </div>
        """.trimIndent())
        assertEquals(ParishVisitFacts(hours, entrance), ParishVisitFacts.extract(contacts))
        val restricted = Jsoup.parse("<p>По воскресеньям с 8 до 19 часов</p>")
        val closed = Jsoup.parse("<p>Вход временно закрыт</p>")
        assertEquals(ParishVisitFacts(entrance = entrance), ParishVisitFacts.combined(listOf(contacts, restricted)))
        assertEquals(ParishVisitFacts(), ParishVisitFacts.combined(listOf(closed, contacts)))
    }

    @Test fun hiddenLabelDoesNotOverrideActualHidingOrConflictingHours() {
        val body = "<p>$hours</p><p>$entrance</p><p>$phone</p>"
        for (attr in listOf("class='field-label-hidden hidden'", "class='element-hidden field-label-hidden'",
            "class='field-label-hidden' hidden", "class='field-label-hidden' aria-hidden='true'",
            "class='field-label-hidden' style='display:none'", "class='field-label-hidden widget'",
            "class='other-field-label-hidden'"))
            assertEquals(attr, ParishVisitFacts(), read("<div $attr>$body</div>"))
        for (note in listOf("Исповедь по будням отменяется, храм открыт до 16 часов",
            "По субботам 8:00–15:00, литургия отменена", "Литургия отменена, по воскресеньям 8–17",
            "Исповедь по будням отменяется. Кроме праздников", "Литургия отменена, по субботам с 8 до 18"))
            assertNull(note, read("<p>$hours</p><p>$note</p>").hours)
    }

    @Test fun onlyAnExplicitPhoneForVerifyingTheTimetableIsDialable() {
        val facts = read("""
            <h2>Расписание богослужений</h2>
            <div>Литургия в 9:00<br>Вечерня в 17:00</div>
            <p>Преподаватель воскресной школы. Тел. 8(901)000-00-00</p>
            <p>В расписании возможны изменения, уточнить можно по телефону храма
            <a href="tel:+73452000011">8(3452) 000-011</a>.</p>
            <p>$phone</p>
            <p>Расписание в другом приходе <a href="/other">здесь</a></p>
        """.trimIndent())
        assertEquals(ParishVisitFacts(schedulePhone = "+73452000011"), facts)
        assertEquals(facts, read("<p>Телефон для уточнения расписания служб — +7 3452 000 011</p>"))
    }

    @Test fun mixedNumbersMissingLabelsOrAnInconsistentLinkAreNeverOffered() {
        for (text in listOf(
            "<p>Телефон храма 8 (3452) 000-011</p>",
            "<h2>Расписание богослужений</h2><p>Телефон для справок 8 (3452) 000-011</p>",
            "<p>Телефон для уточнения расписания занятий: 8 (3452) 000-011</p>",
            "<p>Уточнить расписание богослужений можно по телефону настоятеля: 8 (3452) 000-011</p>",
            "<p>$phone, священник Василий</p>",
            "<p>$phone, 8 (3452) 000-010</p>",
            "<p>$phone</p><p>${phone.replace("011", "012")}</p>",
            "<p>Телефон для уточнения расписания:</p><p>8 (3452) 000-011</p>",
            "<p>Телефон для уточнения расписания: <a href='tel:+73452000099'>8 (3452) 000-011</a></p>",
            "<p>Телефон для уточнения расписания: <a href='tel:+73452000011'>позвонить</a></p>",
            "<p>Расписание уточняйте по телефону 112</p>",
            "<p>Расписание уточняйте по телефону +375 (29) 000-00-00</p>"
        )) assertNull(text, read(text).schedulePhone)
    }

    @Test fun excludesSchoolClassesLibraryAndUnrelatedHours() {
        assertEquals(ParishVisitFacts(access = "Перед входом установлена кнопка вызова персонала"),
            read("<p>Перед входом установлена кнопка вызова персонала.</p>" +
                "<p>Время для звонка: Пн.-Вс. с 8.00 до 17.00.</p>" +
                "<p>Церковная лавка открыта ежедневно с 9 до 19 часов</p>" +
                "<p>График работы библиотеки</p><p>Вторник 17:30–18:30</p>"))
        assertEquals("Храм открыт с 07:30 до 19:45", read("Храм открыт с 07:30 до 19:45.").hours)
        assertEquals("Вход в храм оборудован пандусом", read("Вход в храм оборудован пандусом.").access)
        for (invalid in listOf("с 8:61 до 22:00", "с 20 до 8", "с 6 до 26", "с 9 до 9",
            "с 9 до 12 и с 15 до 18", "по пятницам с 8 до 10", "с 7 до 22 по договорённости"))
            assertNull(invalid, read("<p>Храм открыт $invalid</p>").hours)
    }

    @Test fun neverStripOffExceptionsOrMixBuildings() {
        for (restriction in listOf("Кроме праздников", "В воскресные дни с 6 до 19",
            "По субботам с 6 до 18", "Временно закрыт", "Летом с 8 до 21",
            "Храм открыт с 6 до 17", "В дни ремонта действует другой график")) {
            assertNull(restriction, read("<p>$hours</p><p>$restriction</p>").hours)
            assertNull(restriction, read("<div>$restriction<br>$hours</div>").hours)
        }
        val content = "<p>$hours</p><p>$phone</p><p>$entrance</p>"
        for (other in listOf("Литургия в нижнем храме в 7:00", "Верхний храм", "Храмы прихода",
            "Рядом крестильный храм", "<h2>Храм Покрова</h2><h2>Храм Преображения</h2>"))
            assertEquals(other, ParishVisitFacts(), read("<section>$other$content</section>"))
    }

    @Test fun hiddenAndVisitorContentCannotSupplyEvidence() {
        val facts = "<p>$hours</p><p>$phone</p><p>$entrance</p>"
        for (attribute in listOf("hidden", "aria-hidden=true", "inert", "id=comments", "class='comment-body'",
            "id='external-widget'", "class='d-none'", "style=' DISPLAY: none !important'",
            "style='visibility: hidden'", "style='text-decoration:line-through'"))
            assertEquals(attribute, ParishVisitFacts(), read("<div $attribute>$facts</div>"))
        for (tag in listOf("nav", "aside", "script", "template", "iframe", "blockquote", "del", "noscript"))
            assertEquals(tag, ParishVisitFacts(), read("<$tag>$facts</$tag>"))
        assertEquals(ParishVisitFacts(hours), read("<!--$facts--><p>$hours</p>"))
    }

    @Test fun directionsDoNotLeakContactsOrPickOneOfTwoEntrances() {
        for (suffix in listOf("ул. Полевая, код 5999", "парковки, тел. 8 901 000 00 01",
            "парковки, пишите в чат", "дома. Позвоните помощнику", "a.example.org"))
            assertNull(suffix, read("<p>Вход в храм со стороны $suffix</p>").entrance)
        assertNull(read("<p>$entrance</p><p>Вход в храм со стороны сада</p>").entrance)
        assertNull(read("<p>$entrance</p><p>Вход временно закрыт.</p>").entrance)
    }

    @Test fun oversizedContentFailsClosedRatherThanTakingTheFirstFact() {
        assertEquals(ParishVisitFacts(), read("<p>$hours</p><p>${"а".repeat(120001)}</p>"))
        assertEquals(ParishVisitFacts(), read("<p>$phone</p>" + "<div>".repeat(55) + "храм" + "</div>".repeat(55)))
    }
}
