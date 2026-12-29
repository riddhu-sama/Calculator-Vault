package com.calculatorvault.app.domain

enum class VaultCategory(val label: String) {
    PHOTO("Photos"),
    VIDEO("Videos"),
    PDF("PDFs"),
    DOCUMENT("Documents"),
    NOTE("Notes"),
    ;

    companion object {
        fun fromMimeType(mimeType: String, fileName: String = ""): VaultCategory {
            val mime = mimeType.lowercase()
            val name = fileName.lowercase()
            return when {
                mime.startsWith("image/") -> PHOTO
                mime.startsWith("video/") -> VIDEO
                mime == "application/pdf" || name.endsWith(".pdf") -> PDF
                mime == "text/plain" && name.endsWith(".cvnote") -> NOTE
                else -> DOCUMENT
            }
        }

        fun safeValueOf(value: String): VaultCategory =
            entries.firstOrNull { it.name == value } ?: DOCUMENT
    }
}

enum class SortOrder(val label: String) {
    DATE_DESC("Newest first"),
    DATE_ASC("Oldest first"),
    NAME_ASC("Name (A–Z)"),
    NAME_DESC("Name (Z–A)"),
    SIZE_DESC("Largest first"),
    ;

    companion object {
        fun safeValueOf(value: String): SortOrder =
            entries.firstOrNull { it.name == value } ?: DATE_DESC
    }
}

enum class ThemeMode(val label: String) {
    SYSTEM("System default"),
    LIGHT("Light"),
    DARK("Dark"),
    ;

    companion object {
        fun safeValueOf(value: String): ThemeMode =
            entries.firstOrNull { it.name == value } ?: SYSTEM
    }
}

enum class LockTimeout(val seconds: Int, val label: String) {
    IMMEDIATE(0, "Immediately"),
    SECONDS_30(30, "30 seconds"),
    MINUTE_1(60, "1 minute"),
    MINUTES_5(300, "5 minutes"),
    ;

    companion object {
        fun fromSeconds(seconds: Int): LockTimeout =
            entries.firstOrNull { it.seconds == seconds } ?: SECONDS_30
    }
}

data class VaultFolder(
    val id: String,
    val name: String,
    val parentId: String? = null,
    val colorToken: String = "slate",
    val itemCount: Int = 0,
    val createdAt: Long,
    val updatedAt: Long,
)

data class VaultFile(
    val id: String,
    val folderId: String?,
    val displayName: String,
    val category: VaultCategory,
    val mimeType: String,
    val sizeBytes: Long,
    val encryptedFileName: String,
    val keyVersion: Int,
    val isFavorite: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
    val widthPx: Int? = null,
    val heightPx: Int? = null,
    val durationMs: Long? = null,
    val pageCount: Int? = null,
    val encryptedThumbName: String? = null,
    val encryptionScheme: String = "CVF1-AES256GCM-CHUNKED",
)

data class StorageSummary(
    val totalVaultBytes: Long,
    val encryptedDiskBytes: Long,
    val deviceAvailableBytes: Long,
    val deviceTotalBytes: Long,
    val fileCount: Int,
    val folderCount: Int,
    val countByCategory: Map<VaultCategory, Int>,
    val bytesByCategory: Map<VaultCategory, Long>,
)

data class UserPreferences(
    val hasCompletedOnboarding: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val lockTimeout: LockTimeout = LockTimeout.SECONDS_30,
    val biometricEnabled: Boolean = false,
    val sortOrder: SortOrder = SortOrder.DATE_DESC,
    val failedPinAttempts: Int = 0,
    val lockoutUntilEpochMs: Long = 0L,
)
