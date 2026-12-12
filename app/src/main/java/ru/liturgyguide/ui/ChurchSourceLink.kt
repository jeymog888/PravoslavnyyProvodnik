package ru.liturgyguide.ui

import ru.liturgyguide.model.Parish
import ru.liturgyguide.service.schedule.InternetScheduleState
import ru.liturgyguide.service.schedule.ScheduleDocumentLinks
import ru.liturgyguide.service.schedule.ScheduleSourceChangeBlock
import ru.liturgyguide.service.schedule.ScheduleUrl
import java.net.IDN
import java.net.URI
import java.util.Locale

/** Presentation only. Never use a decoded name for lookup, ownership checks or navigation. */
internal enum class ChurchLinkKind(val label: String) {
    SITE("Сайт прихода"), PAGE("Страница расписания"), IMAGE("Оригинал афиши"),
    PDF("Расписание в PDF"), FILE("Файл расписания"), SOURCE("Источник расписания")
}

internal data class ChurchSourceLink(val url: String, val host: String, val kind: ChurchLinkKind) {
    val parishPage get() = kind == ChurchLinkKind.SITE || kind == ChurchLinkKind.PAGE
}

/** Only Russian labels and an optional literal www are decoded. Any ambiguity keeps the ASCII host. */
private val russianLabel = Regex("[а-яё0-9-]+")
private fun displayHost(ascii: String): String {
    if (!ascii.endsWith(".xn--p1ai")) return ascii
    return runCatching {
        val name = IDN.toUnicode(ascii, IDN.USE_STD3_ASCII_RULES)
        val labels = name.removePrefix("www.").split('.')
        require(labels.size >= 2 && labels.last() == "рф")
        require(labels.all { it.matches(russianLabel) && it.any(Char::isLetter) })
        require(IDN.toASCII(name, IDN.USE_STD3_ASCII_RULES) == ascii)
        name
    }.getOrDefault(ascii)
}

internal fun churchSourceLink(value: String?, parishSite: String?, format: String? = null): ChurchSourceLink? {
    val url = value?.let(ScheduleUrl::publicSource) ?: return null
    val uri = URI(url)
    val host = uri.host ?: return null
    val extension = uri.path.substringAfterLast('/').substringAfterLast('.', "").lowercase(Locale.ROOT)
    val kind = when {
        format == "image" || extension in setOf("jpg", "jpeg", "png", "webp", "gif", "tif", "tiff") -> ChurchLinkKind.IMAGE
        format == "pdf" || extension == "pdf" -> ChurchLinkKind.PDF
        extension in setOf("doc", "docx", "xls", "xlsx", "odt", "rtf", "zip") -> ChurchLinkKind.FILE
        host == "tildacdn.com" || host.endsWith(".tildacdn.com") -> ChurchLinkKind.SOURCE
        parishSite == null || !ScheduleDocumentLinks.sameSite(parishSite, url) -> ChurchLinkKind.SOURCE
        uri.path == "/" && uri.rawQuery == null -> ChurchLinkKind.SITE
        else -> ChurchLinkKind.PAGE
    }
    return ChurchSourceLink(url, displayHost(host), kind)
}

/** Keep the exact source first. A file can additionally have a page linking to it.
 * A multi-image publication can itself point to that page, despite documentFormat=image. */
internal fun churchScheduleLinks(church: Parish, state: InternetScheduleState?, visitorSite: String?): List<ChurchSourceLink> {
    val own = state?.takeIf { it.parishId == church.id }
    val url = scheduleSourceFor(church, own) ?: return emptyList()
    val site = visitorSite?.takeIf {
        (it == ScheduleUrl.publicSource(church.website) || it == own?.website) &&
            (own == null || !own.sourceNeedsVerification && !own.publicationRejected &&
                own.sourceChangeBlock == ScheduleSourceChangeBlock.NONE)
    }
    val publication = own?.publication?.takeIf {
        site != null && it.parishId == church.id && it.timezone == church.timezone &&
            it.website == site && it.sourceUrl == url && it.hasCurrentParserRevision
    }
    // The address in the parish card may be /contacts/ or /index.php. A path alone
    // is not evidence that the fallback site contains a timetable.
    val website = churchSourceLink(site, site)?.takeIf { it.parishPage }?.copy(kind = ChurchLinkKind.SITE)
    if (publication == null && website != null && website.url == url) return listOf(website)
    val format = publication?.takeUnless { it.linkedFrom == url }?.documentFormat
    val target = churchSourceLink(url, site, format) ?: return emptyList()
    if (target.parishPage || site == null) return listOf(target)
    val parent = churchSourceLink(publication?.linkedFrom, site)?.takeIf { it.parishPage } ?: website
    return listOfNotNull(target, parent?.takeUnless { it.url == target.url })
}
