package fr.adrien.aparte.logic

data class Link(val start: Int, val end: Int, val url: String)

private val LINK = Regex("""(?:https?://|www\.)[^\s<>"«»]+|[\w.+-]+@[\w-]+(?:\.[\w-]+)+|\b(?:[a-z0-9-]+\.)+(?:com|fr|org|net|io|dev|app|eu|be|ch|ca|info)\b(?:/[^\s<>"«»]*)?""", RegexOption.IGNORE_CASE)

/** Liens cliquables d'un texte, sans la ponctuation finale. */
fun links(text: String): List<Link> = LINK.findAll(text).mapNotNull { r ->
    var end = r.range.last + 1
    val start = r.range.first
    while (end > start) {
        val c = text[end - 1]
        val open = text.substring(start, end).count { it == '(' }
        val close = text.substring(start, end).count { it == ')' }
        if (c in ".,;:!?…'’]" || c == ')' && close > open) end-- else break
    }
    val v = text.substring(start, end)
    if (v.isEmpty()) null else Link(start, end, when {
        v.startsWith("http", true) -> v
        '@' in v && !v.startsWith("www.", true) && '/' !in v -> "mailto:$v"
        else -> "https://$v"
    })
}.toList()
