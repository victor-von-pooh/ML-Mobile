package io.github.victor_von_pooh.mlmobile.ui.common

import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/** 一覧に出す時刻の形. 例: 11/30 21:05. */
private val TIME_FORMAT = DateTimeFormatter.ofPattern("M/d HH:mm")

/**
 * ML-Studio の時刻の文字 [iso] を端末の時刻帯の「11/30 21:05」にする. 無いか読めなければ null (画面は「-」を出す).
 *
 * 時差付き (`2026-11-30T12:00:00+09:00`) なら端末の時刻帯 [zone] に直す. 時差が無ければ,
 * 書かれた時刻をそのまま出す (ML-Studio が Mac の時刻で書くため, 端末で直すと却ってずれる).
 */
fun formatTime(iso: String?, zone: ZoneId = ZoneId.systemDefault()): String? {
    if (iso.isNullOrBlank()) return null
    return try {
        OffsetDateTime.parse(iso).atZoneSameInstant(zone).format(TIME_FORMAT)
    } catch (_: DateTimeParseException) {
        try {
            LocalDateTime.parse(iso).format(TIME_FORMAT)
        } catch (_: DateTimeParseException) {
            null
        }
    }
}
