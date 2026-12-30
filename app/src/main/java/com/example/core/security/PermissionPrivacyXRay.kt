package com.example.core.security

import com.example.core.engine.AxmlDecoder
import com.example.core.engine.SourceReconstructionEngine
import java.io.File
import java.util.Locale
import java.util.zip.ZipFile
import kotlinx.serialization.Serializable

/**
 * Permission-to-Class Privacy X-Ray (#14):
 * Correlates declared Android permissions in `AndroidManifest.xml` with actual DEX/source classes,
 * privacy-sensitive framework APIs, and embedded 3rd-party analytics/ad SDKs.
 */
object PermissionPrivacyXRay {

    @Serializable
    data class PermissionRuleSpec(
        val permissionSuffix: String,
        val category: String,
        val severity: ThreatSeverity,
        val rationale: String,
        val apiKeywords: List<String>
    )

    @Serializable
    data class PermissionClassMapping(
        val fullPermission: String,
        val shortName: String,
        val category: String,
        val severity: ThreatSeverity,
        val rationale: String,
        val matchedClasses: List<String> = emptyList(),
        val matchedApiSignals: List<String> = emptyList(),
        val correlatedSdks: List<String> = emptyList()
    )

    @Serializable
    data class SdkPrivacyProfile(
        val name: String,
        val category: String,
        val riskNote: String,
        val matchedIndicators: List<String> = emptyList()
    )

    @Serializable
    data class PrivacyXRayReport(
        val targetName: String,
        val privacyRiskScore: Int,
        val privacyGrade: String,
        val declaredPermissionsCount: Int,
        val permissions: List<PermissionClassMapping>,
        val detectedSdks: List<SdkPrivacyProfile>,
        val summaryNotes: List<String>
    )

    private data class SdkRule(
        val name: String,
        val category: String,
        val riskNote: String,
        val markers: List<String>,
        val likelyPermissions: Set<String>
    )

    private val PERMISSION_RULES = listOf(
        PermissionRuleSpec(
            permissionSuffix = "ACCESS_FINE_LOCATION",
            category = "Precise Location",
            severity = ThreatSeverity.HIGH,
            rationale = "Can pinpoint real-time GPS coordinates of the device.",
            apiKeywords = listOf("LocationManager", "FusedLocationProviderClient", "getLastKnownLocation", "requestLocationUpdates", "LocationRequest")
        ),
        PermissionRuleSpec(
            permissionSuffix = "ACCESS_COARSE_LOCATION",
            category = "Approximate Location",
            severity = ThreatSeverity.MEDIUM,
            rationale = "Can determine city/cell-tower location via Wi-Fi and cell triangulation.",
            apiKeywords = listOf("LocationManager", "WifiManager", "TelephonyManager.getCellLocation", "getScanResults")
        ),
        PermissionRuleSpec(
            permissionSuffix = "ACCESS_BACKGROUND_LOCATION",
            category = "Background Location",
            severity = ThreatSeverity.CRITICAL,
            rationale = "Allows location tracking even when the app is closed or backgrounded.",
            apiKeywords = listOf("LocationManager", "FusedLocationProviderClient", "WorkManager", "JobService", "ForegroundService")
        ),
        PermissionRuleSpec(
            permissionSuffix = "CAMERA",
            category = "Camera Hardware",
            severity = ThreatSeverity.HIGH,
            rationale = "Grants direct access to front/rear cameras to capture photos or video frames.",
            apiKeywords = listOf("CameraManager", "openCamera", "CameraX", "ProcessCameraProvider", "Camera.open", "ImageCapture")
        ),
        PermissionRuleSpec(
            permissionSuffix = "RECORD_AUDIO",
            category = "Microphone Audio",
            severity = ThreatSeverity.HIGH,
            rationale = "Can record ambient sound and voice through the device microphone.",
            apiKeywords = listOf("AudioRecord", "MediaRecorder", "setAudioSource", "SpeechRecognizer", "AudioManager")
        ),
        PermissionRuleSpec(
            permissionSuffix = "READ_CONTACTS",
            category = "Address Book",
            severity = ThreatSeverity.HIGH,
            rationale = "Reads stored phone numbers, emails, and contact names.",
            apiKeywords = listOf("ContactsContract", "CONTENT_URI", "content://com.android.contacts", "ContentResolver")
        ),
        PermissionRuleSpec(
            permissionSuffix = "READ_SMS",
            category = "SMS Messages",
            severity = ThreatSeverity.CRITICAL,
            rationale = "Reads incoming OTP codes and private text conversations.",
            apiKeywords = listOf("Telephony.Sms", "content://sms", "SmsMessage", "createFromPdu")
        ),
        PermissionRuleSpec(
            permissionSuffix = "SEND_SMS",
            category = "Send SMS",
            severity = ThreatSeverity.CRITICAL,
            rationale = "Can send paid/premium SMS messages without user prompt.",
            apiKeywords = listOf("SmsManager", "sendTextMessage", "sendMultipartTextMessage")
        ),
        PermissionRuleSpec(
            permissionSuffix = "READ_PHONE_STATE",
            category = "Device Identifiers",
            severity = ThreatSeverity.MEDIUM,
            rationale = "Accesses carrier info, SIM serial, and device phone state.",
            apiKeywords = listOf("TelephonyManager", "getDeviceId", "getImei", "getSubscriberId", "getLine1Number", "getSimOperator")
        ),
        PermissionRuleSpec(
            permissionSuffix = "QUERY_ALL_PACKAGES",
            category = "Installed App Inventory",
            severity = ThreatSeverity.HIGH,
            rationale = "Enumerates all installed apps on the device for profiling or targeting.",
            apiKeywords = listOf("getInstalledPackages", "getInstalledApplications", "queryIntentActivities", "PackageManager")
        ),
        PermissionRuleSpec(
            permissionSuffix = "REQUEST_INSTALL_PACKAGES",
            category = "APK Installation",
            severity = ThreatSeverity.CRITICAL,
            rationale = "Allows prompting or installing secondary APK payloads.",
            apiKeywords = listOf("PackageInstaller", "ACTION_INSTALL_PACKAGE", "application/vnd.android.package-archive")
        ),
        PermissionRuleSpec(
            permissionSuffix = "SYSTEM_ALERT_WINDOW",
            category = "Screen Overlay",
            severity = ThreatSeverity.CRITICAL,
            rationale = "Draws floating overlays on top of other apps (tapjacking / credential phishing risk).",
            apiKeywords = listOf("TYPE_APPLICATION_OVERLAY", "canDrawOverlays", "WindowManager.LayoutParams")
        ),
        PermissionRuleSpec(
            permissionSuffix = "POST_NOTIFICATIONS",
            category = "Notifications",
            severity = ThreatSeverity.LOW,
            rationale = "Displays persistent or promotional notifications.",
            apiKeywords = listOf("NotificationManager", "NotificationCompat", "notify(")
        ),
        PermissionRuleSpec(
            permissionSuffix = "INTERNET",
            category = "Network Egress",
            severity = ThreatSeverity.INFO,
            rationale = "Enables outbound HTTP/HTTPS/socket network traffic.",
            apiKeywords = listOf("OkHttpClient", "HttpURLConnection", "Retrofit", "Socket(", "WebSocket", "openConnection")
        ),
        PermissionRuleSpec(
            permissionSuffix = "MANAGE_EXTERNAL_STORAGE",
            category = "Broad File Storage",
            severity = ThreatSeverity.HIGH,
            rationale = "Grants read/write access across shared external storage.",
            apiKeywords = listOf("Environment.getExternalStorageDirectory", "ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION", "FileOutputStream")
        )
    )

    private val SDK_RULES = listOf(
        SdkRule(
            name = "Google Firebase Analytics",
            category = "Analytics & Telemetry",
            riskNote = "Collects app usage events, device model, and Firebase installation IDs.",
            markers = listOf("com.google.firebase.analytics", "com/google/firebase/analytics", "FirebaseAnalytics"),
            likelyPermissions = setOf("INTERNET", "ACCESS_NETWORK_STATE")
        ),
        SdkRule(
            name = "Google AdMob / GMS Ads",
            category = "Advertising SDK",
            riskNote = "Queries advertising ID and network/location signals for ad targeting.",
            markers = listOf("com.google.android.gms.ads", "com/google/android/gms/ads", "AdvertisingIdClient"),
            likelyPermissions = setOf("INTERNET", "ACCESS_COARSE_LOCATION")
        ),
        SdkRule(
            name = "AppsFlyer Attribution",
            category = "Attribution / Tracking",
            riskNote = "Tracks install attribution, deep links, and device fingerprinting metadata.",
            markers = listOf("com.appsflyer", "com/appsflyer", "AppsFlyerLib"),
            likelyPermissions = setOf("INTERNET", "READ_PHONE_STATE")
        ),
        SdkRule(
            name = "Adjust Attribution",
            category = "Attribution / Tracking",
            riskNote = "Measures install campaigns and session telemetry.",
            markers = listOf("com.adjust.sdk", "com/adjust/sdk", "AdjustConfig"),
            likelyPermissions = setOf("INTERNET")
        ),
        SdkRule(
            name = "Meta / Facebook SDK",
            category = "Social & Ad Attribution",
            riskNote = "Tracks app events and shares attribution data with Meta Graph endpoints.",
            markers = listOf("com.facebook.appevents", "com/facebook/appevents", "FacebookSdk"),
            likelyPermissions = setOf("INTERNET")
        ),
        SdkRule(
            name = "Sentry / Crashlytics",
            category = "Crash Diagnostics",
            riskNote = "Uploads stack traces and device metadata on unhandled exceptions.",
            markers = listOf("io.sentry", "com.google.firebase.crashlytics", "FirebaseCrashlytics"),
            likelyPermissions = setOf("INTERNET")
        ),
        SdkRule(
            name = "Unity Ads / Analytics",
            category = "Game Monetization",
            riskNote = "Serves rewarded/interstitial video ads and game metrics.",
            markers = listOf("com.unity3d.ads", "com/unity3d/ads", "UnityAds"),
            likelyPermissions = setOf("INTERNET")
        ),
        SdkRule(
            name = "OneSignal Push",
            category = "Push & Engagement",
            riskNote = "Registers push tokens and notification interaction metrics.",
            markers = listOf("com.onesignal", "com/onesignal", "OneSignal"),
            likelyPermissions = setOf("INTERNET", "POST_NOTIFICATIONS")
        )
    )

    fun analyzeWorkspace(
        bundle: SourceReconstructionEngine.AnalysisBundle,
        sourceUnits: Map<String, String> = emptyMap()
    ): PrivacyXRayReport {
        val units = LinkedHashMap<String, String>(sourceUnits)
        bundle.nodes.forEach { n ->
            if (units.size < 400) {
                units[n.virtualPath] = "${n.displayName}\n${n.virtualPath}\n${n.summary}"
            }
        }
        val workspaceFile = File(bundle.workspacePath)
        val extraPerms = extractPermissionsFromArchive(workspaceFile)
        val manifestPerms = bundle.manifestSummary?.permissions ?: emptyList()
        val combinedPerms = (manifestPerms + extraPerms).distinct()
        return analyzeFromCorpus(
            targetName = bundle.displayName,
            declaredPermissions = combinedPerms,
            sourceUnits = units
        )
    }

    fun analyzeFromCorpus(
        targetName: String,
        declaredPermissions: List<String>,
        sourceUnits: Map<String, String>
    ): PrivacyXRayReport {
        val normalizedPerms = declaredPermissions.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val corpusBuilder = StringBuilder()
        sourceUnits.forEach { (path, code) ->
            corpusBuilder.append(path).append('\n').append(code.take(32_768)).append('\n')
        }
        val corpus = corpusBuilder.toString()

        // 1. Identify third-party SDKs
        val detectedSdks = SDK_RULES.mapNotNull { rule ->
            val hits = rule.markers.filter { corpus.contains(it, ignoreCase = true) }
            if (hits.isEmpty()) null else {
                SdkPrivacyProfile(
                    name = rule.name,
                    category = rule.category,
                    riskNote = rule.riskNote,
                    matchedIndicators = hits
                )
            }
        }

        // 2. Map every declared permission -> matching classes & API calls
        val mappings = normalizedPerms.map { perm ->
            val shortName = perm.substringAfterLast('.')
            val rule = PERMISSION_RULES.firstOrNull { it.permissionSuffix.equals(shortName, ignoreCase = true) }
                ?: PermissionRuleSpec(
                    permissionSuffix = shortName,
                    category = inferCategory(shortName),
                    severity = if (shortName.startsWith("READ_") || shortName.startsWith("WRITE_")) ThreatSeverity.MEDIUM else ThreatSeverity.LOW,
                    rationale = "Declared Android permission capability ($shortName).",
                    apiKeywords = emptyList()
                )

            val matchedClasses = LinkedHashSet<String>()
            val matchedSignals = LinkedHashSet<String>()

            if (rule.apiKeywords.isNotEmpty()) {
                for ((unitName, unitBody) in sourceUnits) {
                    val unitHits = rule.apiKeywords.filter { kw ->
                        unitBody.contains(kw, ignoreCase = true) || unitName.contains(kw, ignoreCase = true)
                    }
                    if (unitHits.isNotEmpty()) {
                        matchedClasses.add(unitName.substringBeforeLast('.').replace('/', '.'))
                        matchedSignals.addAll(unitHits)
                    }
                    if (matchedClasses.size >= 12) break
                }
            }

            val sdks = SDK_RULES.filter { sdk ->
                shortName in sdk.likelyPermissions && detectedSdks.any { it.name == sdk.name }
            }.map { it.name }

            PermissionClassMapping(
                fullPermission = perm,
                shortName = shortName,
                category = rule.category,
                severity = rule.severity,
                rationale = rule.rationale,
                matchedClasses = matchedClasses.toList(),
                matchedApiSignals = matchedSignals.toList(),
                correlatedSdks = sdks
            )
        }.sortedWith(compareByDescending<PermissionClassMapping> { it.severity.weight }.thenByDescending { it.matchedClasses.size })

        // Compute 0..100 Privacy Risk Score
        var score = 0
        mappings.forEach { m ->
            val base = when (m.severity) {
                ThreatSeverity.CRITICAL -> 22
                ThreatSeverity.HIGH -> 13
                ThreatSeverity.MEDIUM -> 7
                ThreatSeverity.LOW -> 3
                ThreatSeverity.INFO -> 1
            }
            val bonus = if (m.matchedClasses.isNotEmpty()) 3 else 0
            score += base + bonus
        }
        score += (detectedSdks.count { !it.category.contains("Diagnostics", ignoreCase = true) } * 4)
        score = score.coerceIn(0, 100)

        val grade = when {
            score >= 75 -> "F"
            score >= 55 -> "D"
            score >= 35 -> "C"
            score >= 15 -> "B"
            else -> "A"
        }

        val notes = buildList {
            if (mappings.isEmpty()) {
                add("No sensitive Android permissions declared (or non-APK project).")
            } else {
                val activeCount = mappings.count { it.matchedClasses.isNotEmpty() }
                add("${mappings.size} declared permission(s); $activeCount linked directly to classes/APIs in code.")
                val critical = mappings.filter { it.severity == ThreatSeverity.CRITICAL }
                if (critical.isNotEmpty()) {
                    add("High-impact capabilities: ${critical.joinToString { it.shortName }}.")
                }
            }
            if (detectedSdks.isNotEmpty()) {
                add("Detected ${detectedSdks.size} third-party SDK(s): ${detectedSdks.joinToString { it.name }}.")
            }
        }

        return PrivacyXRayReport(
            targetName = targetName,
            privacyRiskScore = score,
            privacyGrade = grade,
            declaredPermissionsCount = mappings.size,
            permissions = mappings,
            detectedSdks = detectedSdks,
            summaryNotes = notes
        )
    }

    fun extractPermissionsFromArchive(file: File): List<String> {
        if (!file.exists() || !file.isFile) return emptyList()
        val ext = file.name.lowercase(Locale.ROOT)
        if (!ext.endsWith(".apk") && !ext.endsWith(".zip")) return emptyList()
        return runCatching {
            ZipFile(file).use { zip ->
                val mf = zip.getEntry("AndroidManifest.xml") ?: return@use emptyList()
                val raw = zip.getInputStream(mf).use { inp -> inp.readNBytes(1024 * 1024) }
                val xml = if (raw.size >= 4 && raw[0] == '<'.code.toByte()) {
                    String(raw, Charsets.UTF_8)
                } else {
                    AxmlDecoder.decode(raw)
                }
                Regex("""uses-permission[^>]*android:name\s*=\s*"([^"]+)"""")
                    .findAll(xml)
                    .map { it.groupValues[1].trim() }
                    .filter { it.isNotEmpty() }
                    .distinct()
                    .toList()
            }
        }.getOrDefault(emptyList())
    }

    private fun inferCategory(shortName: String): String = when {
        shortName.contains("LOCATION") -> "Location"
        shortName.contains("CAMERA") -> "Camera"
        shortName.contains("AUDIO") || shortName.contains("MICROPHONE") -> "Microphone"
        shortName.contains("STORAGE") || shortName.contains("MEDIA_") -> "Storage & Media"
        shortName.contains("BLUETOOTH") -> "Bluetooth / Nearby"
        shortName.contains("WIFI") || shortName.contains("NETWORK") -> "Network"
        else -> "System Capability"
    }
}
