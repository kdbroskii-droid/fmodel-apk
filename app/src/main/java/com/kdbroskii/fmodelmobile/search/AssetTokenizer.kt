package com.kdbroskii.fmodelmobile.search

/**
 * Splits an asset name or internal path into lowercase search tokens.
 *
 * Unreal asset names/paths come in several conventions that all need to
 * split sensibly, e.g.:
 *   "BuildPlacedDown_Stair"      -> [build, placed, down, stair]
 *   "SM_Stair_01"                -> [sm, stair, 01]
 *   "/Game/Props/Stairs/Wood01"  -> [game, props, stairs, wood, 01]
 *   "buildplaceddown-stair"      -> [buildplaceddown, stair]  (plain lowercase
 *                                    compounds can't be split without a
 *                                    dictionary — handled by substring +
 *                                    fuzzy matching in AssetSearcher instead)
 *
 * This never reads file contents and has no awareness of specific games —
 * it operates purely on whatever strings the parser has already indexed.
 */
object AssetTokenizer {

    private val nonAlphaNumeric = Regex("[^a-zA-Z0-9]+")
    private val camelBoundary = Regex("(?<=[a-z0-9])(?=[A-Z])")
    private val letterDigitBoundary = Regex("(?<=[a-zA-Z])(?=[0-9])|(?<=[0-9])(?=[a-zA-Z])")

    /** Produces the token list used for indexing and for matching a search query. */
    fun tokenize(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()

        val withSeparatorsSplit = raw.replace(nonAlphaNumeric, " ")
        val withCamelSplit = withSeparatorsSplit.replace(camelBoundary, " ")
        val withDigitSplit = withCamelSplit.replace(letterDigitBoundary, " ")

        return withDigitSplit
            .lowercase()
            .split(" ")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }

    /** Builds a single normalized, space-joined string for fast substring checks. */
    fun normalizedJoin(raw: String): String = tokenize(raw).joinToString(" ")
}
