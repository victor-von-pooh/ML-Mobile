package io.github.victor_von_pooh.mlmobile.ui.common

import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

/** 一覧に表示する時刻の形. 例: 11/30 21:05. */
private val TIME_FORMAT = DateTimeFormatter.ofPattern("M/d HH:mm", Locale.ROOT)

/** 詳細の画面に表示する時刻の形 (年を含む). 例: 2026/11/30 21:05. */
private val FULL_TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy/M/d HH:mm", Locale.ROOT)

/** [formatTime] と同じ読み方で, 年を含む「2026/11/30 21:05」の形にする. 無いか読めなければ null. */
fun formatFullTime(iso: String?, zone: ZoneId = ZoneId.systemDefault()): String? =
    formatTime(iso, zone, FULL_TIME_FORMAT)

/**
 * ML-Studio の時刻の文字 [iso] を端末のタイムゾーンの「11/30 21:05」にする. 無いか読めなければ null (画面は「-」を表示する).
 *
 * 時差付き (`2026-11-30T12:00:00+09:00`) なら端末のタイムゾーン [zone] に直す. 時差が無ければ,
 * 書かれた時刻をそのまま返す (ML-Studio が Mac の時刻で書くため, 端末で直すと却ってずれる).
 */
fun formatTime(
    iso: String?,
    zone: ZoneId = ZoneId.systemDefault(),
    format: DateTimeFormatter = TIME_FORMAT,
): String? {
    if (iso.isNullOrBlank()) return null
    return try {
        OffsetDateTime.parse(iso).atZoneSameInstant(zone).format(format)
    } catch (_: DateTimeParseException) {
        try {
            LocalDateTime.parse(iso).format(format)
        } catch (_: DateTimeParseException) {
            null
        }
    }
}

/**
 * 2 つの時刻の文字 [startIso] から [endIso] までの秒. どちらかが無いか読めなければ null.
 *
 * 時差の無い時刻は [zone] の時刻とみなす (2 つとも同じ書き方なら, 差はタイムゾーンによらない).
 * 終わりが始めより前なら null (時計のずれで負の時間や 0 秒を返さないため).
 */
fun secondsBetween(startIso: String?, endIso: String?, zone: ZoneId = ZoneId.systemDefault()): Double? {
    val start = parseInstant(startIso, zone) ?: return null
    val end = parseInstant(endIso, zone) ?: return null
    val millis = end.toEpochMilli() - start.toEpochMilli()
    return if (millis < 0L) null else millis / 1000.0
}

/** 時刻の文字 [iso] を時刻にする. 読み方は [formatTime] と同じ (時差の無い時刻は [zone] の時刻とみなす). 無いか読めなければ null. */
fun parseInstant(iso: String?, zone: ZoneId = ZoneId.systemDefault()): java.time.Instant? {
    if (iso.isNullOrBlank()) return null
    return try {
        OffsetDateTime.parse(iso).toInstant()
    } catch (_: DateTimeParseException) {
        try {
            LocalDateTime.parse(iso).atZone(zone).toInstant()
        } catch (_: DateTimeParseException) {
            null
        }
    }
}
