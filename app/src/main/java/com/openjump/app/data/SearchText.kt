package com.openjump.app.data

import java.text.Normalizer
import java.util.Locale

/** Normalizes free-text history searches for case- and accent-insensitive matching. */
internal fun String.normalizeForSearch(): String = Normalizer
    .normalize(this, Normalizer.Form.NFD)
    .replace("\\p{Mn}+".toRegex(), "")
    .lowercase(Locale.ROOT)

/** Escapes SQL LIKE wildcards (`\`, `%`, `_`) so user search input is matched literally with `ESCAPE '\'`. */
internal fun String.escapeSqlLike(): String = replace("\\", "\\\\")
    .replace("%", "\\%")
    .replace("_", "\\_")

/** Normalizes and escapes a user search term for SQLite `LIKE '%' || :search || '%' ESCAPE '\'`. */
internal fun String.normalizeForSqlLikeSearch(): String = normalizeForSearch().escapeSqlLike()
