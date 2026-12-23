package ap.panini.procrastaint.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import ap.panini.procrastaint.data.entities.TaskTag
import ap.panini.procrastaint.util.Parsed
import ap.panini.procrastaint.util.Time
import kotlin.collections.mutableListOf
import kotlin.collections.plusAssign

/**
 * Parsed text a text with the highlighted range
 *
 * @param text
 * @param range
 * @param show if true, it shows the extracted text as primary color or else it removes the extracted text
 */
@Composable
fun rememberParsedText(
    text: String,
    parsed: Parsed?,
    selectedTime: Int,
    show: Boolean = true,
): AnnotatedString {
    val primaryColor = MaterialTheme.colorScheme.primary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary

    return remember(text, parsed, selectedTime, show) {
        // the same title that would be saved
        if (!show && parsed != null) return@remember AnnotatedString(parsed.textExtracted(selectedTime))

        val extracted = mutableListOf<Extracted>()

        parsed?.let {
            val time = it.times.getOrNull(selectedTime)?.extractedRange
            if (time != null) {
                extracted += Extracted.Time(time)
            }

            extracted += it.tags.map { Extracted.Tag(it.tag, it.extractedRange) }
        }

        extracted.sortBy { it.range.first }

        try {
            buildAnnotatedString {
                if (parsed == null || extracted.isEmpty()) {
                    append(text)
                    return@buildAnnotatedString
                }

                var currentIndex = 0

                for (item in extracted) {
                    val range = item.range
                    if (currentIndex < range.first) {
                        append(text.substring(currentIndex, range.first))
                    }

                    withStyle(
                        style = SpanStyle(
                            color = when (item) {
                                is Extracted.Tag -> item.tag.toRgbOrNull()?.let {
                                    Color(it.first, it.second, it.third)
                                } ?: tertiaryColor

                                else -> primaryColor
                            }
                        )
                    ) {
                        append(text.substring(range))
                    }

                    currentIndex = range.last + 1
                }

                if (currentIndex < text.length) {
                    append(text.substring(currentIndex))
                }
            }
        } catch (_: Exception) {
            AnnotatedString(text)
        }
    }
}

private sealed class Extracted(val range: IntRange) {
    class Time(range: IntRange) : Extracted(range)
    class Tag(val tag: TaskTag, range: IntRange) : Extracted(range)
}
