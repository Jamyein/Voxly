package com.voxly.core.util

import java.util.Locale

/**
 * Formats a gain value as "±x.xx dB".
 *
 * Pinned to [Locale.US] so values written into tags (and shown in UI) are
 * identical across device locales — the previous per-site `String.format`
 * used the default locale, which yields "1,50 dB" on comma-decimal locales.
 */
fun formatGainDb(value: Float): String = String.format(Locale.US, "%.2f dB", value)
