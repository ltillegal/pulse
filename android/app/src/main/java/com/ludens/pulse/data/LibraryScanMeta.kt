package com.ludens.pulse.data

import android.content.Context

/// Lightweight metadata for deciding whether the library needs a startup scan.
object LibraryScanMeta {
    private const val PREFS = "library_scan_meta"
    private const val KEY_AT = "lastScanAt"
    private const val KEY_SIGNATURE = "signature"

    fun lastScanAt(context: Context): Long =
        prefs(context).getLong(KEY_AT, 0L)

    fun signature(context: Context): String? =
        prefs(context).getString(KEY_SIGNATURE, null)

    fun record(context: Context, signature: String, at: Long = System.currentTimeMillis()) {
        prefs(context).edit()
            .putLong(KEY_AT, at)
            .putString(KEY_SIGNATURE, signature)
            .apply()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
