package com.example.smartkeyboard.backup

/** Safe error categories: messages never contain passwords, clips, learned text, or keys. */
class BackupException(
    val reason: Reason,
    cause: Throwable? = null
) : Exception(reason.name, cause) {
    enum class Reason {
        INVALID_PASSWORD,
        WRONG_PASSWORD_OR_CORRUPT,
        UNSUPPORTED_VERSION,
        INVALID_FORMAT,
        INVALID_CONTENT,
        FILE_TOO_LARGE,
        IO_ERROR,
        CRYPTO_ERROR,
        EXPORT_VERIFICATION_FAILED,
        RESTORE_VERIFICATION_FAILED,
        RESTORE_ROLLBACK_FAILED
    }
}
