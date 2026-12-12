package ru.liturgyguide.service

import ru.liturgyguide.model.Parish
import java.util.Locale

/** Editorial reading only. Never a source of hymns, a parish profile or a service date. */
internal data class ParishStory(
    val scope: Scope,
    val title: String,
    val text: String,
    val sources: List<Reference>
) {
    enum class Scope { BUILDING, NAME, GENERAL }
    data class Reference(val label: String, val url: String)
}

internal object ParishStories {
    private const val AZBUKA = "https://azbyka.ru"
    private const val MONASTERY = "https://monastery.ru"
    private const val SRETENSKY = "$MONASTERY/bogosluzhenie/raspisanie-bogosluzheniy/"
    private const val NAKHABINO = "https://vsecnahabino.cerkov.ru/"
    private const val OPALIKHA_RECORD = "https://mosmit.ru/eparhy/temple/3_ch353/"

    // Pins describe the reviewed buildings in churches.json. Even a verified website can
    // represent more than one building. Do not infer a match by name, distance or host.
    private data class Building(
        val id: String, val name: String, val city: String, val address: String,
        val website: String, val source: String, val latitude: Double? = null, val longitude: Double? = null
    ) {
        fun matches(p: Parish) = id == p.id && name == p.name && city == p.city && address == p.address &&
            website == p.website && source == p.sourceUrl && latitude == p.latitude && longitude == p.longitude
    }

    private fun sretensky(id: String, name: String) = Building(id, "Сретенский монастырь. $name", "Москва",
        "Большая Лубянка, 19 · $name", SRETENSKY, "$SRETENSKY?day=09.11.2026")

    private val monasteryDirectory = ParishStory.Reference("Храмы Сретенского монастыря", "$MONASTERY/monastyr/khramy-obiteli/")

    private val reviewed = mapOf(
        Building("elisavetinsky_opalikha", "Елисаветинский храм в Опалихе", "Красногорск, Опалиха",
            "Московская область, Красногорск, мкр. Опалиха, ул. Пушкина, 2",
            "https://xn----7sbbgncsdakjgxi3cgfp8d.xn--p1ai/", OPALIKHA_RECORD, 55.8255306, 37.2434583) to
            ParishStory(ParishStory.Scope.BUILDING, "Великая княгиня Елисавета",
                "Храм в Опалихе посвящён святой Елисавете Феодоровне. В Москве она основала Марфо-Мариинскую обитель. " +
                    "При обители работала больница для женщин и детей из бедных семей.",
                listOf(ParishStory.Reference("Московская митрополия", OPALIKHA_RECORD),
                    ParishStory.Reference("История Марфо-Мариинской обители", "https://www.mmom.ru/mmom/istoriya-obiteli/"))),
        Building("vsetsaritsa_nakhabino", "Храм иконы Божией Матери \"Всецарица\" в Нахабино", "Нахабино",
            "Московская область, городской округ Красногорск, Нахабино", NAKHABINO, NAKHABINO, 55.8406389, 37.1733056) to
            ParishStory(ParishStory.Scope.BUILDING, "Икона «Всецарица»",
                "В Нахабине деревянный храм с крышей в форме шатра заложили при городской больнице в 2011 году. " +
                    "Храм назван в честь иконы Богородицы «Всецарица». По-гречески её называют «Пантанасса».",
                listOf(ParishStory.Reference("Приход в Нахабине", NAKHABINO),
                    ParishStory.Reference("Об иконе · Азбука веры", "$AZBUKA/days/ikona-vsecarica-pantanassa"))),
        sretensky("sretensky_old", "Храм Сретения Владимирской иконы Божией Матери") to
            ParishStory(ParishStory.Scope.BUILDING, "Встреча Владимирской иконы",
                "«Сретение» значит «встреча». В 1395 году москвичи встретили здесь икону Богородицы, " +
                    "которую принесли из Владимира. Старый собор Сретенского монастыря освятили в 1679 году.",
                listOf(monasteryDirectory, ParishStory.Reference("О встрече иконы · Азбука веры", "$AZBUKA/days/ikona-vladimirskaja"))),
        sretensky("sretensky_new", "Храм Воскресения Христова и Новомучеников и Исповедников Церкви Русской") to
            ParishStory(ParishStory.Scope.BUILDING, "Память о пострадавших за веру",
                "Новый собор освятили в 2017 году. Он посвящён Воскресению Христову и новомученикам и исповедникам " +
                    "Церкви Русской. Так Церковь называет святых, сохранивших веру во Христа во время гонений в XX веке.",
                listOf(monasteryDirectory, ParishStory.Reference("Рассказ священника о новомучениках",
                    "$MONASTERY/svyatye/novomucheniki-eto-vysochayshiy-obrazets/")))
    )

    private val general = ParishStory(ParishStory.Scope.GENERAL, "Кому посвящён храм?",
        "Посмотрите на икону над входом. Иногда она подсказывает, в честь какого святого или события назван храм. " +
            "В одном храме может быть несколько алтарей, и у каждого своё посвящение.",
        listOf(ParishStory.Reference("Об иконе у входа · Фома",
            "https://foma.ru/mozhno-li-ne-vhodya-v-hram-uznat-ego-nazvanie.html"),
            ParishStory.Reference("О храмовом празднике · Азбука веры", "$AZBUKA/xramovyj-prazdnik")))

    private val prefix = Regex("""(?:церковь|храм|собор|часовня) (?:(?:в честь|во имя) )?(.+)""")
    private val spaces = Regex("""[\p{Zs}]+""")

    fun forChurch(parish: Parish): ParishStory {
        val pinned = reviewed.entries.firstOrNull { it.key.id == parish.id }
        if (pinned != null) return if (pinned.key.matches(parish)) pinned.value else general
        return byName(parish.name) ?: general
    }

    /** Only the entire named dedication may match. Do not strip place names, institutions,
     * secondary altars, numbers or other qualifiers. In particular never fall back to shortName. */
    internal fun byName(name: String): ParishStory? {
        if (name.length !in 1..300 || name.any(Char::isISOControl)) return null
        val normalized = name.trim().lowercase(Locale.ROOT).replace('ё', 'е')
            .replace(spaces, " ").trimEnd('.', ',', ' ')
        val subject = prefix.matchEntire(normalized)?.groupValues?.get(1) ?: return null
        val key = subject.removeSurrounding("«", "»").removeSurrounding("\"")
            .replace("«казанская»", "казанская").replace("\"казанская\"", "казанская")
        return topics[key]
    }

    // Exact aliases are deliberately finite. The material describes the name only.
    private val topics = buildMap<String, ParishStory> {
        fun topic(title: String, text: String, reference: String, vararg names: String,
            extra: ParishStory.Reference? = null, label: String = "Азбука веры") {
            val story = ParishStory(ParishStory.Scope.NAME, title, text,
                listOfNotNull(ParishStory.Reference(label, AZBUKA + reference), extra))
            for (name in names) check(put(name, story) == null)
        }
        topic("Николай Чудотворец",
            "Николай был епископом города Миры. В его житии рассказывается, как однажды ночью он тайно " +
                "оставил золото бедному отцу трёх дочерей.",
            "/days/sv-nikolaj-mirlikijskij",
            "николая чудотворца", "святителя николая чудотворца", "святого николая чудотворца",
            "святителя николая мирликийского чудотворца")
        topic("Покров Богородицы",
            "По преданию, во время службы в Константинополе Богородица молилась за людей и простёрла над " +
                "ними своё покрывало. Так праздник говорит о её защите.",
            "/days/prazdnik-pokrov-presvjatoj-vladychicy-nashej-bogorodicy-i-prisnodevy-marii",
            "покрова пресвятой богородицы")
        topic("Святая Троица",
            "Христиане верят в единого Бога в трёх Лицах. Это Отец, Сын и Святой Дух. Слово «Живоначальная» " +
                "напоминает, что Бог даёт жизнь.",
            "/troica",
            "троицы живоначальной", "святой троицы", "живоначальной троицы", "пресвятой троицы",
            "святой живоначальной троицы", "пресвятой живоначальной троицы",
            extra = ParishStory.Reference("Значение слова · Церковнославянский словарь",
                "$AZBUKA/otechnik/Spravochniki/polnyj-pravoslavnyj-tserkovnoslavjanskij-slovar/7"))
        topic("Успение Богородицы",
            "Успение значит «засыпание». Так Церковь называет смерть Девы Марии. В этом слове слышна надежда " +
                "на воскресение, как во сне — на пробуждение.",
            "/days/prazdnik-uspenie-presvjatoj-vladychicy-nashej-bogorodicy-i-prisnodevy-marii",
            "успения пресвятой богородицы")
        topic("Рождество Богородицы",
            "В этот праздник вспоминают рождение Марии, матери Иисуса Христа. По преданию, её родители " +
                "Иоаким и Анна долго ждали ребёнка.",
            "/days/prazdnik-rozhdestvo-presvjatoj-vladychicy-nashej-bogorodicy-i-prisnodevy-marii",
            "рождества пресвятой богородицы")
        topic("Архангел Михаил",
            "В молитвах Михаила называют Архистратигом. Это греческое слово значит «военачальник». Михаила " +
                "почитают как предводителя ангельского воинства.",
            "/arxistratig",
            "михаила архангела", "архангела михаила", "архистратига михаила",
            extra = ParishStory.Reference("Праздник архангела Михаила",
                "$AZBUKA/days/sv-sobor-arhistratiga-mihaila-i-prochih-nebesnyh-sil-besplotnyh"))
        topic("Казанская икона Божией Матери",
            "Икона получила имя по городу Казани. По преданию, после пожара 1579 года девочка Матрона и её " +
                "мать нашли образ Богородицы на пепелище.",
            "/days/ikona-kazanskaja",
            "казанской иконы божией матери", "иконы божией матери казанская", "иконы божьей матери казанская",
            "казанской иконы божьей матери")
        topic("Рождество Христово",
            "Иисус родился в Вифлееме. Евангелист Лука рассказывает, как пастухи узнали от ангела о Его " +
                "рождении и нашли Младенца в яслях.",
            "/biblia/?Lk.2",
            "рождества христова",
            extra = ParishStory.Reference("О Рождестве · Азбука веры",
                "$AZBUKA/days/prazdnik-rozhdestvo-gospoda-boga-i-spasa-nashego-iisusa-hrista"), label = "Евангелие от Луки, глава 2")
        topic("Преображение Господне",
            "На горе трое учеников увидели Христа преображённым. Его лицо засияло, а одежда стала белой, как " +
                "свет. Об этом рассказывает Евангелие от Матфея.",
            "/biblia/?Mt.17",
            "спаса преображения", "преображения господня",
            extra = ParishStory.Reference("О Преображении · Азбука веры",
                "$AZBUKA/days/prazdnik-preobrazhenie-gospoda-boga-i-spasa-nashego-iisusa-hrista"), label = "Евангелие от Матфея, глава 17")
        topic("Георгий Победоносец",
            "Римский воин Георгий принял смерть за веру во Христа. С ним связано и предание о всаднике, " +
                "который спас девушку от змея.",
            "/days/sv-georgij-pobedonosec",
            "георгия победоносца", "великомученика георгия победоносца")
        topic("Вознесение Господне",
            "На сороковой день после Пасхи Церковь вспоминает, как воскресший Христос благословил учеников и " +
                "на их глазах вознёсся на небо.",
            "/days/prazdnik-voznesenie-gospodne",
            "вознесения господня")
        topic("Апостолы Пётр и Павел",
            "Пётр был рыбаком и стал учеником Христа. Павел прежде преследовал христиан. Оба посвятили жизнь " +
                "тому, чтобы рассказывать людям о Христе.",
            "/days/p-rybak-i-knizhnik",
            "петра и павла", "святых апостолов петра и павла", "апостолов петра и павла", label = "Рыбак и книжник · Азбука веры")
        topic("Воскресение Христово",
            "На Пасху христиане празднуют воскресение Иисуса Христа из мёртвых. В память об этом событии и " +
                "назван день недели — воскресенье.",
            "/voskresene",
            "воскресения христова",
            extra = ParishStory.Reference("О Пасхе · Азбука веры",
                "$AZBUKA/paskha"))
        topic("Сергий Радонежский",
            "В детстве Сергия звали Варфоломеем. Он стал монахом и основал монастырь, который мы знаем как " +
                "Троице-Сергиеву лавру.",
            "/days/sv-sergij-radonezhskij",
            "сергия радонежского", "преподобного сергия радонежского")
        topic("Пророк Илия",
            "Илия — пророк из Ветхого Завета. В Библии рассказывается, как после долгой засухи он поднялся " +
                "на гору, помолился Богу и пошёл дождь.",
            "/otechnik/Serafim_Slobodskoj/zakon-bozhij/101",
            "илии пророка", "пророка илии",
            extra = ParishStory.Reference("Житие пророка Илии",
                "$AZBUKA/days/sv-ilija-fesvitjanin"), label = "Закон Божий · Протоиерей Серафим Слободской")
        topic("Александр Невский",
            "Князь Александр известен победой на реке Неве. Перед смертью он стал монахом и получил имя " +
                "Алексий. Поэтому в церковном календаре у князя можно встретить два имени.",
            "/days/sv-aleksandr-v-shime-aleksij-nevskij",
            "александра невского", "святого благоверного князя александра невского",
            "святого князя александра невского")
        topic("Богоявление",
            "Так называют праздник Крещения Христа в реке Иордан. В песнопении праздника вспоминают голос " +
                "Отца и Святого Духа, явившегося в виде голубя.",
            "/days/prazdnik-svjatoe-bogojavlenie-kreshchenie-gospoda-boga-i-spasa-nashego-iisusa-hrista",
            "богоявления господня", "крещения господня")
        topic("Спас Нерукотворный",
            "По преданию, когда Христос вытер лицо платом, на ткани остался Его образ. Отсюда и слово " +
                "«нерукотворный». Плат в церковных книгах называют убрусом.",
            "/days/ikona-savior-spas-nerukotvornyj",
            "спаса нерукотворного образа", "нерукотворного образа спасителя")
        topic("Благовещение",
            "В названии слышны слова «благая весть». Архангел Гавриил сообщил Марии, что она станет матерью " +
                "Иисуса Христа.",
            "/days/prazdnik-blagoveshchenie-presvjatoj-bogorodicy",
            "благовещения пресвятой богородицы")
        topic("Иоанн Богослов",
            "Иоанн был одним из ближайших учеников Христа. После распятия Учителя он заботился о Его Матери. " +
                "На иконах рядом с евангелистом Иоанном иногда изображают орла.",
            "/days/sv-ioann-bogoslov",
            "иоанна богослова", "апостола иоанна богослова")
    }
}
