package com.villamediana.sound.online

/**
 * YouTube shortens big numbers in the viewer's language ("132 mi de visualizações", "1,2 mil",
 * "12 M de vistas"); NewPipe only knows the English letters (K, M, B) right after the digits, so in
 * Portuguese or Spanish "132 mi" would be read as 132. Before NewPipe reads an answer, those counts are
 * written with K/M/B — only next to the words of a count (views, subscribers, watching, likes) or as a
 * whole value ("1,2 mil"), never inside a title.
 */
object LocalCounts {
    private const val SPACE = """(?:\s|\x{00A0}|\x{202F}|\\u00a0|\\u202f)"""

    private val beforeWord = Regex(
        """(\d+(?:[.,]\d+)?)$SPACE?(mil${SPACE}?M|mil|mi|bi|mill\.|M|k|K|B)(?=$SPACE+(?:de$SPACE+)?(?:visualiza|vistas|views|reproducci|inscrit|suscriptor|assistindo|espectador|personas|curtida|me gusta|gostei))""",
    )

    private val wholeValue = Regex(""""(\d+(?:[.,]\d+)?)$SPACE(mil${SPACE}?M|mil|mi|bi|M)"""")

    private fun letter(word: String): String {
        val w = word.replace(Regex(SPACE), " ").lowercase()
        return when {
            w.startsWith("mil") && w.endsWith("m") -> "B"
            w == "mil" || w == "k" -> "K"
            w == "mi" || w == "m" || w == "mill." -> "M"
            w == "bi" || w == "b" -> "B"
            else -> word
        }
    }

    /** [body] with its local counts in NewPipe's letters (unchanged when there are none). */
    fun fix(body: String): String {
        if (!body.contains("mil") && !body.contains(" mi") && !body.contains(" M") && !body.contains(" bi") && !body.contains(" ")) return body
        val first = beforeWord.replace(body) { m -> m.groupValues[1] + letter(m.groupValues[2]) }
        return wholeValue.replace(first) { m -> "\"" + m.groupValues[1] + letter(m.groupValues[2]) + "\"" }
    }
}
