package com.ludens.pulse.data

/// Process-wide Full entitlement, mirrored from AppSettings so the audio
/// managers can check it without a Context.
object FullAccess {
    @Volatile
    var isFull: Boolean = false
}
