package dev.anix.dash.protocol

/** The next turn and trip summary, as read from Google Maps' navigation notification. */
data class NavInfo(
    val distance: String?,     // "300 m"
    val instruction: String,   // "Turn right onto Main Road"
    val arrival: String?,      // "17:42" or "5:42 PM"
    val remainingTime: String?, // "18 min"
    val remainingDistance: String?, // "12 km"
    val maneuver: Maneuver? = null, // set by the in-app router; Maps sends a picture instead
)

/**
 * Turns the text fields of Maps' ongoing navigation notification into [NavInfo].
 *
 * Maps does not document this format and changes it between versions and
 * languages, so every rule here is lenient: whatever can't be recognised is
 * passed through as the instruction text instead of being dropped.
 */
object MapsNavParser {
    private val DISTANCE = Regex("""(?i)\b(\d+(?:[.,]\d+)?)\s?(km|m|mi|ft|yd)\b""")
    private val CLOCK = Regex("""(?i)\b(\d{1,2}:\d{2}(?:\s?[ap]\.?m\.?)?)""")
    private val DURATION = Regex("""(?i)\b(\d+\s?(?:h|hr|hrs|hour|hours)(?:\s?\d+\s?(?:min|mins))?|\d+\s?(?:min|mins))\b""")
    private val SEPARATORS = Regex("""\s*[·•|,–-]\s*""")

    fun parse(title: CharSequence?, text: CharSequence?, subText: CharSequence?): NavInfo? {
        val t = title?.toString()?.trim().orEmpty()
        val x = text?.toString()?.trim().orEmpty()
        val s = subText?.toString()?.trim().orEmpty()
        if (t.isEmpty() && x.isEmpty()) return null

        // The distance to the next turn is usually the title ("300 m"), sometimes its start ("300 m · Turn right").
        val titleDistance = DISTANCE.find(t)?.takeIf { it.range.first == 0 }
        val distance = titleDistance?.value ?: DISTANCE.find(x)?.takeIf { it.range.first == 0 }?.value

        val instruction = buildList {
            val restOfTitle = if (titleDistance != null) t.removeRange(titleDistance.range) else t
            add(restOfTitle.trim().trimStart('·', '-', '–', '|', ',').trim())
            val restOfText = if (titleDistance == null && distance != null) x.removePrefix(distance) else x
            add(restOfText.trim().trimStart('·', '-', '–', '|', ',').trim())
        }.filter { it.isNotEmpty() }.joinToString(" ")

        // Trip summary, e.g. "18 min · 12 km · 17:42 ETA".
        val arrival = CLOCK.find(s)?.groupValues?.get(1)
        val remainingTime = DURATION.find(s)?.value
        val remainingDistance = DISTANCE.find(s)?.value

        return NavInfo(
            distance = distance,
            instruction = instruction.ifEmpty { listOf(t, x).filter { it.isNotEmpty() }.joinToString(" ") },
            arrival = arrival,
            remainingTime = remainingTime,
            remainingDistance = remainingDistance,
        )
    }

    private val EXIT = Regex("""(?i)\b(exit|stop|end|quit|close)\b""")

    /** True for the button on Maps' navigation notification that ends navigation ("Exit navigation"). */
    fun isExitAction(title: CharSequence?): Boolean = title != null && EXIT.containsMatchIn(title)

    /** Splits a summary line on the separators Maps uses; handy for showing the raw text. */
    fun summaryParts(subText: CharSequence?): List<String> =
        subText?.toString()?.split(SEPARATORS)?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
}
