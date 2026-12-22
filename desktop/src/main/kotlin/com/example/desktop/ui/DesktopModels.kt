package com.example.desktop.ui

import kotlinx.serialization.Serializable

enum class DesktopScreen {
    WORKBENCH,
    DEVICE_EXPLORER,
    DECOMPILER,
    SEARCH
}

enum class ExplorerFilter(val label: String) {
    ALL("All Files"),
    CODE("All Code"),
    ORIGINAL("Original Sources"),
    DECOMPILED("Decompiled"),
    METADATA("Metadata / Inferred"),
    NATIVE("Native / Binary"),
    ASSETS("Assets & Resources"),
    IMAGES("Images"),
    MEDIA("Audio & Video")
}

enum class DesktopDeviceCategory(val label: String) {
    ALL("All"),
    INSPECTABLE("All Binaries"),
    APK_DEX("APK / DEX"),
    DOTNET_PE(".NET / PE DLL / EXE"),
    IOS_IPA("iOS / IPA"),
    IMAGES("Images"),
    MEDIA("Media"),
    DOCUMENTS("Documents"),
    ARCHIVES("Archives")
}

enum class DesktopSortMode(val label: String) {
    NAME_ASC("Name (A–Z)"),
    NAME_DESC("Name (Z–A)"),
    SIZE_DESC("Size (Largest)"),
    SIZE_ASC("Size (Smallest)"),
    DATE_DESC("Date (Newest)"),
    DATE_ASC("Date (Oldest)")
}

@Serializable
data class RecentDesktopProject(
    val projectId: String,
    val displayName: String,
    val archivePath: String,
    val projectDir: String,
    val primaryLanguage: String,
    val primaryFramework: String,
    val fileSizeBytes: Long = 0L,
    val classCount: Int = 0,
    val overallConfidence: Float = 0.7f,
    val timestampMs: Long
)

@Serializable
data class DesktopPreferences(
    val darkTheme: Boolean = false
)
