package com.cypher.music.data

import java.text.Normalizer

/**
 * Accent-insensitive (NFD) text matcher used across Library, Search, and Android Auto
 * so queries like "musica" or "jose" match "Música" and "José".
 */
object SearchTextMatcher {
    private val COMBINING_MARKS = Regex("\\p{Mn}+")

    fun normalize(input: String): String {
        if (input.isEmpty()) return ""
        return COMBINING_MARKS.replace(Normalizer.normalize(input, Normalizer.Form.NFD), "")
            .lowercase()
            .trim()
    }

    fun matches(text: String, query: String): Boolean {
        val normQuery = normalize(query)
        if (normQuery.isEmpty()) return true
        return normalize(text).contains(normQuery)
    }

    fun matchesAny(query: String, vararg fields: String?): Boolean {
        val normQuery = normalize(query)
        if (normQuery.isEmpty()) return true
        return fields.any { field -> !field.isNullOrBlank() && normalize(field).contains(normQuery) }
    }
}
