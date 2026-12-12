package com.akillibaston.domain.nav

import java.text.Normalizer

object TurkishNormalizer {
    private val nonAlnumRegex = Regex("[^a-z0-9\\s]")
    private val multiSpaceRegex = Regex("\\s+")

    /** Matches Python config.normalize_tr() character-for-character. */
    fun normalize(input: String): String {
        if (input.isBlank()) return ""
        val sb = StringBuilder(input.length)
        for (ch in input) {
            sb.append(
                when (ch) {
                    'ç', 'Ç' -> 'c'
                    'ğ', 'Ğ' -> 'g'
                    'ı', 'I', 'İ', 'i' -> 'i'
                    'ö', 'Ö' -> 'o'
                    'ş', 'Ş' -> 's'
                    'ü', 'Ü' -> 'u'
                    'â', 'Â' -> 'a'
                    'î', 'Î' -> 'i'
                    'û', 'Û' -> 'u'
                    else -> ch.lowercaseChar()
                }
            )
        }
        val decomposed = Normalizer.normalize(sb.toString(), Normalizer.Form.NFKD)
        val ascii = buildString(decomposed.length) {
            for (c in decomposed) {
                if (Character.getType(c) != Character.NON_SPACING_MARK.toInt()) {
                    append(c)
                }
            }
        }
        return ascii
            .replace(nonAlnumRegex, " ")
            .replace(multiSpaceRegex, " ")
            .trim()
    }
}
