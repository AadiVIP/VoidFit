package com.voidstack.fitness.database.mapper

/**
 * Forgiving enum resolution.
 *
 * Values cross three boundaries that can disagree: bundled asset rows written by
 * the Python builder, network payloads, and user data restored from an older
 * backup. Any of them can carry a name this build does not know. Falling back to
 * a sane default keeps the app running; throwing would turn one bad row into a
 * crash on every screen that reads the table.
 */
internal inline fun <reified E : Enum<E>> enumOrElse(name: String?, fallback: E): E =
    name?.let { raw ->
        enumValues<E>().firstOrNull { it.name.equals(raw, ignoreCase = true) }
    } ?: fallback

/** Same, but nullable: unknown or blank input yields null rather than a default. */
internal inline fun <reified E : Enum<E>> enumOrNull(name: String?): E? =
    name?.takeIf { it.isNotBlank() }?.let { raw ->
        enumValues<E>().firstOrNull { it.name.equals(raw, ignoreCase = true) }
    }

/** Splits a comma-separated token list, dropping blanks and trimming. */
internal fun splitTokens(raw: String?): List<String> =
    raw?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()

/** Joins tokens deterministically so unchanged sets produce identical strings. */
internal fun joinTokens(tokens: Collection<String>): String =
    tokens.map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted().joinToString(",")
