package pt.walintel.core.text

import java.text.Normalizer

private val COMBINING_MARKS = Regex("\\p{M}+")
private val WHITESPACE = Regex("\\s+")
private val NON_KEY_CHARS = Regex("[^A-Z0-9]")

/** Uppercase, accent-free, single-spaced, trimmed. */
fun normalize(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFD)
        .replace(COMBINING_MARKS, "")
        .uppercase()
        .replace(WHITESPACE, " ")
        .trim()

/** Uppercase and keep only [A-Z0-9]; accents are deliberately not folded (they are dropped). */
fun descriptionKey(s: String): String = s.uppercase().replace(NON_KEY_CHARS, "")
