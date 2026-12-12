package ru.liturgyguide.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import ru.liturgyguide.model.Parish
import ru.liturgyguide.model.WorshipKind
import ru.liturgyguide.service.PersonalReading
import ru.liturgyguide.service.schedule.AndroidScheduleDocumentExtractor
import ru.liturgyguide.service.schedule.PdfScheduleTextExtractor
import ru.liturgyguide.service.schedule.ScheduleVenue
import ru.liturgyguide.service.schedule.InternetService
import ru.liturgyguide.service.schedule.ScheduleDocument
import ru.liturgyguide.service.schedule.ScheduleDocumentParser
import ru.liturgyguide.service.schedule.ScheduleParseDisposition
import ru.liturgyguide.service.schedule.ScheduleResponse
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt

internal data class PosterChoice(val reading: PersonalReading, val title: String, val page: Int)
internal class PersonalPoster(val bytes: ByteArray, val type: String, val choices: List<PosterChoice>)

internal suspend fun readPersonalPoster(context: Context, uri: Uri, church: Parish, today: LocalDate): PersonalPoster {
    val bytes = runInterruptible(Dispatchers.IO) {
        require(uri.scheme == "content")
        val limit = AndroidScheduleDocumentExtractor.MAX_DOCUMENT_BYTES
        val descriptor = context.contentResolver.openAssetFileDescriptor(uri, "r") ?: throw IOException()
        descriptor.use { asset ->
            if (asset.length > limit) throw IOException("size")
            asset.createInputStream().use { input ->
                val buffer = ByteArray(16 * 1024)
                val out = ByteArrayOutputStream()
                while (true) {
                    if (Thread.interrupted()) throw InterruptedException()
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (count == 0 || count > limit - out.size()) throw IOException("size")
                    out.write(buffer, 0, count)
                }
                out.toByteArray()
            }
        }
    }
    val signature = bytes.take(12).map { it.toInt() and 255 }
    val type = when {
        signature.take(5) == listOf(37, 80, 68, 70, 45) -> "application/pdf"
        signature.take(8) == listOf(137, 80, 78, 71, 13, 10, 26, 10) -> "image/png"
        signature.take(3) == listOf(255, 216, 255) -> "image/jpeg"
        signature.take(4) == listOf(82, 73, 70, 70) && signature.drop(8) == listOf(87, 69, 66, 80) -> "image/webp"
        else -> throw IOException("format")
    }
    // A file name, URI or directory never supplies a date or publisher for a personal note.
    val document = AndroidScheduleDocumentExtractor(context).extract(ScheduleResponse("local:poster", bytes, type))
        ?: throw IOException()
    val choices = withContext(Dispatchers.Default) { personalPosterChoices(document, church, today) }
    return PersonalPoster(bytes, type, choices)
}

// Printed dates/times explicitly given in another system need a human interpretation.
private val addressFooter = Regex("""(?iu)^адрес(?:\s+храма)?\s*:\s*(.+)$""")
private val alternateCalendarOrZone = Regex(
    """(?iu)(?:стар(?:ому|ого|ый)\s+стил|ст\.\s*ст\.|юлианск|\b(?:UTC|GMT|МСК|MSK)\b|московск(?:ое|ому)\s+врем|по\s+московскому)""")

/** Retain only events accepted in the entire file AND independently anchored to one physical page. */
internal fun personalPosterChoices(document: ScheduleDocument, church: Parish, today: LocalDate): List<PosterChoice> {
    if (document.pages.isEmpty() || document.pages.size > PdfScheduleTextExtractor.MAX_PAGES ||
        document.pages.any { it.sourceTruncated || it.ocrFailure != null }) return emptyList()
    // A distinct building on any page may own a later page without a repeated heading.
    if (document.pages.any { page ->
            page.lines.any { line ->
                val source = line.venueEvidence ?: line.text
                val address = addressFooter.matchEntire(source.trim())?.groupValues?.get(1)
                val sameAddress = address != null && church.address.trim().equals(address.trim(), ignoreCase = true)
                alternateCalendarOrZone.containsMatchIn(line.text) || !sameAddress &&
                    !ScheduleVenue.matches(line.venue ?: ScheduleVenue.inlineLabel(source), church)
            }
        }) return emptyList()
    val whole = ScheduleDocumentParser.inspect(document, today, church)
    if (whole.disposition != ScheduleParseDisposition.PARSED || whole.safetyConflict ||
        whole.unresolvedWithdrawal || whole.withdrawsAll || whole.yearInferred) return emptyList()
    val pageNumbers = mutableMapOf<InternetService, MutableList<Int>>()
    document.pages.forEachIndexed { index, page ->
        val part = if (document.pages.size == 1) whole else
            ScheduleDocumentParser.inspect(document.copy(pages = listOf(page)), today, church)
        if (!part.yearInferred && !part.safetyConflict && !part.unresolvedWithdrawal)
            part.events.forEach { pageNumbers.getOrPut(it) { mutableListOf() }.add(index) }
    }
    val starts = whole.events.groupingBy { it.date to it.time }.eachCount()
    val zone = runCatching { ZoneId.of(church.timezone) }.getOrNull() ?: return emptyList()
    return whole.events.mapNotNull { event ->
        val page = pageNumbers[event]?.singleOrNull() ?: return@mapNotNull null
        if (starts[event.date to event.time] != 1) return@mapNotNull null
        val day = runCatching { LocalDate.parse(event.date) }.getOrNull() ?: return@mapNotNull null
        val clock = runCatching { LocalTime.parse(event.time) }.getOrNull() ?: return@mapNotNull null
        if (day < today || zone.rules.getValidOffsets(day.atTime(clock)).size != 1) return@mapNotNull null
        // PersonalReading has a single book and one start. A composite row cannot fit without changing its meaning.
        val kind = when (event.title.trim().lowercase(Locale.ROOT)) {
            "литургия", "божественная литургия", "ранняя литургия", "поздняя литургия",
            "ранняя божественная литургия", "поздняя божественная литургия" -> WorshipKind.LITURGY
            "вечерня", "великая вечерня" -> WorshipKind.VESPERS
            "всенощная", "всенощное бдение", "воскресная всенощная", "воскресное всенощное бдение" -> WorshipKind.VIGIL
            "утреня" -> WorshipKind.MATINS
            else -> WorshipKind.entries.singleOrNull { it.title.equals(event.title.trim(), ignoreCase = true) }
        } ?: return@mapNotNull null
        val reading = PersonalReading(church.id, event.date, kind, event.time, kind == WorshipKind.MATINS && clock.hour >= 12)
        if (reading.validFor(church)) PosterChoice(reading, event.title, page) else null
    }
}

/** Render the same bytes used for recognition, including if the provider later changes the selected file. */
internal suspend fun posterPageBitmap(context: Context, poster: PersonalPoster, pageIndex: Int): Bitmap? =
    withContext(Dispatchers.IO) {
        try {
            currentCoroutineContext().ensureActive()
            if (poster.type == "application/pdf") {
                val file = File.createTempFile("personal-poster-", ".pdf", context.cacheDir)
                try {
                    file.writeBytes(poster.bytes)
                    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                        PdfRenderer(descriptor).use { pdf ->
                            pdf.openPage(pageIndex).use { page ->
                                val scale = 1800.0 / maxOf(page.width, page.height).coerceAtLeast(1)
                                val bmp = Bitmap.createBitmap((page.width * scale).roundToInt().coerceAtLeast(1),
                                    (page.height * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                                bmp.eraseColor(Color.WHITE)
                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                bmp
                            }
                        }
                    }
                } finally { file.delete() }
            } else {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(poster.bytes, 0, poster.bytes.size, bounds)
                if (bounds.outWidth !in 1..30_000 || bounds.outHeight !in 1..30_000) return@withContext null
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2000) sample *= 2
                BitmapFactory.decodeByteArray(poster.bytes, 0, poster.bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { null }
    }
