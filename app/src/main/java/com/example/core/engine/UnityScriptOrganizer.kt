package com.example.core.engine

import java.util.Locale

/**
 * Classifies Unity scripts (IL2CPP metadata types and Mono managed DLL classes) into
 * clean, scannable gameplay folders so movement, physics, networking, and UI code
 * can be found immediately instead of buried inside a single giant dump.cs file.
 */
object UnityScriptOrganizer {

    enum class ScriptCategory(val folderName: String, val priority: Int, val label: String) {
        MOVEMENT("Movement & Locomotion", 0, "Movement / Physics / Player"),
        NETWORKING("Networking & Multiplayer", 1, "Multiplayer / RPC / Netcode"),
        GAMEPLAY("Gameplay & Modes", 2, "Game Loop / Items / Modes"),
        CAMERA_AUDIO_VFX("Camera, Audio & VFX", 3, "Camera / Sound / Animation"),
        UI_MENUS("UI & Menus", 4, "UI / HUD / Settings"),
        CORE_GAME("Core & Utilities", 5, "Game Core / Helpers"),
        ENGINE_THIRD_PARTY("Engine & Third-Party", 6, "Unity / System / SDK")
    }

    private val FRAMEWORK_NS_PREFIXES = listOf(
        "System",
        "Microsoft",
        "Mono",
        "UnityEngine",
        "UnityEditor",
        "Unity.",
        "UnityEngineInternal",
        "TMPro",
        "Newtonsoft",
        "Google",
        "Firebase",
        "Oculus",
        "Meta.XR",
        "Valve.VR",
        "Steam",
        "BouncyCastle",
        "ICSharpCode",
        "JetBrains",
        "Antlr",
        "Grpc",
        "Protobuf",
        "LitJson",
        "DOTween",
        "DG.Tweening",
        "Cysharp",
        "UniRx",
        "Zenject",
        "Extenject",
        "Sirenix",
        "Odin",
        "FMOD",
        "Wwise",
        "AOT",
        "Internal",
        "__f__AnonymousType"
    )

    private val MOVEMENT_CLASS_KEYWORDS = listOf(
        "locomot", "movement", "mover", "motor", "player", "gtplayer", "gorilla",
        "charactermove", "charactercontroller", "playercontroller", "firstperson", "thirdperson",
        "rig", "vrrig", "xrrig", "body", "hand", "arm", "climbing", "climb", "wallrun",
        "jump", "swim", "fly", "glide", "slide", "dash", "sprint", "walk", "run",
        "physics", "gravity", "velocity", "momentum", "rigidbody", "collider", "groundcheck",
        "snapturn", "smoothturn", "turner", "teleport", "input", "joyst", "joystick",
        "headset", "controller", "tracker", "capsule", "step", "bounce", "surface",
        "slip", "ice", "friction", "speed", "boost", "impulse", "force", "launch",
        "grapple", "swing", "zipline", "rope", "ledge", "crouch", "prone", "dodge",
        "parkour", "stamina", "steering", "kinematic", "ragdoll", "ik"
    )

    private val MOVEMENT_MEMBER_KEYWORDS = listOf(
        "velocity", "maxarm", "maxjump", "jumpmultiplier", "jumpspeed", "movespeed",
        "walkspeed", "runspeed", "sprintspeed", "gravity", "rigidbody", "raycast",
        "spherecast", "boxcast", "ground", "surface", "slippercentage", "climb",
        "unclip", "turnamount", "snapturn", "handfollower", "headcollider", "bodycollider",
        "leftHand", "rightHand", "teleport", "impulse", "addforce", "setvelocity",
        "fixedupdate", "isgrounded", "wasgrounded", "currentvelocity", "averagevelocity",
        "velocitylimit", "drag", "friction", "bounce", "push", "pull"
    ).map { it.lowercase(Locale.US) }

    private val NETWORK_KEYWORDS = listOf(
        "photon", "pun", "fusion", "mirror", "fishnet", "netcode", "network",
        "multiplayer", "lobby", "room", "matchmak", "rpc", "sync", "playfab",
        "voice", "server", "client", "socket", "websocket", "packet", "session",
        "connect", "disconnect", "ownership", "authority", "replicate", "ping",
        "region", "guild", "party", "friend", "presence", "mothership"
    )

    private val GAMEPLAY_KEYWORDS = listOf(
        "gamemanager", "gamemode", "manager", "mode", "tag", "infect", "hunt",
        "battle", "paintbrawl", "round", "score", "health", "damage", "heal",
        "weapon", "gun", "projectile", "bullet", "hit", "combat", "attack",
        "item", "equip", "cosmetic", "wardrobe", "holdable", "throwable", "grab",
        "shop", "store", "economy", "currency", "shiny", "coin", "gem", "quest",
        "inventory", "loot", "enemy", "bot", "ai", "agent", "patrol", "npc",
        "spawn", "respawn", "checkpoint", "map", "level", "scene", "zone", "trigger",
        "door", "button", "interact", "collect", "achievement", "save", "data"
    )

    private val CAMERA_AUDIO_VFX_KEYWORDS = listOf(
        "camera", "cam", "fov", "audio", "sound", "music", "sfx", "mixer",
        "particle", "vfx", "effect", "shader", "material", "texture", "light",
        "shadow", "animat", "blend", "postprocess", "bloom", "render", "skybox",
        "trail", "decal", "haptic", "vibrat", "rumble"
    )

    private val UI_KEYWORDS = listOf(
        "ui", "hud", "menu", "panel", "dialog", "modal", "screen", "canvas",
        "popup", "toast", "banner", "widget", "label", "tooltip", "settings",
        "options", "computer", "terminal", "keyboard", "scoreboard", "leaderboard",
        "browser", "list", "scroll", "tab", "slider", "toggle", "dropdown", "icon"
    )

    fun isFrameworkOrThirdParty(namespace: String, assemblyName: String = ""): Boolean {
        if (assemblyName.equals("Assembly-CSharp", ignoreCase = true) ||
            assemblyName.equals("Assembly-CSharp.dll", ignoreCase = true) ||
            assemblyName.equals("Assembly-CSharp-firstpass.dll", ignoreCase = true)
        ) {
            return FRAMEWORK_NS_PREFIXES.any { prefix ->
                namespace == prefix || namespace.startsWith("$prefix.")
            }
        }
        val asmLow = assemblyName.lowercase(Locale.US)
        if (asmLow.startsWith("unityengine") ||
            asmLow.startsWith("unity.") ||
            asmLow.startsWith("system") ||
            asmLow.startsWith("mono.") ||
            asmLow.startsWith("mscorlib") ||
            asmLow.startsWith("netstandard") ||
            asmLow.startsWith("newtonsoft") ||
            asmLow.startsWith("unity.textmeshpro") ||
            asmLow.startsWith("google.") ||
            asmLow.startsWith("firebase.")
        ) {
            return true
        }
        return FRAMEWORK_NS_PREFIXES.any { prefix ->
            namespace == prefix || namespace.startsWith("$prefix.")
        }
    }

    fun classifyWithDetails(
        namespace: String,
        name: String,
        assemblyName: String = "",
        methodNames: List<String> = emptyList(),
        fieldNames: List<String> = emptyList(),
        extraHints: List<String> = emptyList()
    ): UnityTrainingCorpusClassifier.ClassificationResult {
        return UnityTrainingCorpusClassifier.classify(
            namespace = namespace,
            name = name,
            assemblyName = assemblyName,
            methodNames = methodNames,
            fieldNames = fieldNames,
            extraHints = extraHints
        )
    }

    fun classifyType(
        namespace: String,
        name: String,
        assemblyName: String = "",
        methodNames: List<String> = emptyList(),
        fieldNames: List<String> = emptyList()
    ): ScriptCategory = classifyWithDetails(
        namespace = namespace,
        name = name,
        assemblyName = assemblyName,
        methodNames = methodNames,
        fieldNames = fieldNames
    ).category

    fun formatSubTagBanner(
        result: UnityTrainingCorpusClassifier.ClassificationResult
    ): String {
        val tagPart = if (result.subTags.isNotEmpty()) {
            result.subTags.joinToString(" ") { "[$it]" }
        } else "none"
        val pct = (result.confidence * 100f).toInt()
        val stats = UnityTrainingCorpusClassifier.stats()
        return buildString {
            appendLine("// Category   : ${result.category.folderName} (${result.category.label})")
            appendLine("// Detected   : $tagPart | Confidence: $pct% (corpus: ${stats.sampleCount} scripts, ${stats.vocabularySize} tokens)")
            if (result.matchedFeatures.isNotEmpty()) {
                appendLine("// Features   : ${result.matchedFeatures.take(8).joinToString(", ")}")
            }
        }
    }

    fun movementMatchReasons(
        name: String,
        namespace: String,
        methodNames: List<String>,
        fieldNames: List<String>
    ): List<String> {
        val reasons = LinkedHashSet<String>()
        val res = classifyWithDetails(namespace, name, methodNames = methodNames, fieldNames = fieldNames)
        res.subTags.forEach { reasons.add(it) }
        val fullLow = "$namespace.$name".lowercase(Locale.US)
        MOVEMENT_CLASS_KEYWORDS.firstOrNull { fullLow.contains(it) }?.let {
            reasons.add("type:$it")
        }
        for (m in methodNames) {
            val ml = m.lowercase(Locale.US)
            if (MOVEMENT_MEMBER_KEYWORDS.any { ml.contains(it) }) {
                reasons.add("method:$m")
                if (reasons.size >= 6) break
            }
        }
        for (f in fieldNames) {
            if (reasons.size >= 9) break
            val fl = f.lowercase(Locale.US)
            if (MOVEMENT_MEMBER_KEYWORDS.any { fl.contains(it) }) {
                reasons.add("field:$f")
            }
        }
        return reasons.toList()
    }

    fun safeFileName(name: String): String {
        val cleaned = name
            .replace('<', '_')
            .replace('>', '_')
            .replace('`', '_')
            .replace(Regex("""[^A-Za-z0-9_.\-]"""), "_")
            .trim('_')
        return cleaned.ifBlank { "AnonymousType" }
    }

    fun safeNamespacePath(namespace: String): String {
        if (namespace.isBlank()) return ""
        return namespace.split('.')
            .filter { it.isNotBlank() }
            .joinToString("/") { safeFileName(it) }
    }

    fun isUnityAssetBundleMagic(bytes: ByteArray): Boolean {
        if (bytes.size < 7) return false
        val ascii = String(bytes, 0, minOf(bytes.size, 12), Charsets.US_ASCII)
        return ascii.startsWith("UnityFS") || ascii.startsWith("UnityWeb") || ascii.startsWith("UnityRaw")
    }

    fun isUnityBundleOrAssetPath(path: String, isUnityArchive: Boolean): Boolean {
        val low = path.lowercase(Locale.US)
        val fileName = low.substringAfterLast('/')
        if (low.endsWith(".unity3d") || low.endsWith(".assets") || low.endsWith(".ress") ||
            low.endsWith(".sharedassets") || low.endsWith(".resource") ||
            fileName == "globalgamemanagers" || fileName == "globalgamemanagers.assets" ||
            fileName == "unity default resources" || fileName == "unity_builtin_extra" ||
            fileName.matches(Regex("""level\d+(\.resS)?""")) ||
            fileName.matches(Regex("""sharedassets\d+\.assets(\.resS)?"""))
        ) {
            return true
        }
        if (low.endsWith(".bundle") && (
                isUnityArchive ||
                    low.contains("/aa/") ||
                    low.contains("assets/aa/") ||
                    low.contains("bin/data/") ||
                    low.contains("unity")
                )
        ) {
            return true
        }
        return false
    }

    private data class IndexedEntry(
        val displayTitle: String,
        val assemblyName: String,
        val category: ScriptCategory,
        val result: UnityTrainingCorpusClassifier.ClassificationResult,
        val fieldsSummary: List<String>,
        val methodsSummary: List<String>
    )

    private fun collectEntries(
        restored: Il2CppMetadataRestorer.Il2CppRestoreReport?,
        dotNetTypes: List<Pair<String, DotNetPeParser.DotNetTypeInfo>>
    ): List<IndexedEntry> {
        val out = ArrayList<IndexedEntry>()
        restored?.restoredTypes?.forEach { t ->
            val mNames = t.methods.map { it.name }
            val fNames = t.fields.map { it.name }
            val res = classifyWithDetails(
                namespace = t.namespace,
                name = t.name,
                assemblyName = t.assemblyName,
                methodNames = mNames,
                fieldNames = fNames
            )
            val nsPrefix = if (t.namespace.isNotBlank()) "${t.namespace}." else ""
            val fieldStrs = t.fields.take(16).map { "${it.typeName.ifBlank { "var" }} ${it.name}" }
            val methodStrs = t.methods.take(20).map { m ->
                val rva = m.rvaHex?.let { " @ $it" } ?: ""
                "${m.name}(${m.params.joinToString(", ") { it.ifBlank { "arg" } }})$rva"
            }
            out.add(
                IndexedEntry(
                    displayTitle = "$nsPrefix${t.name}",
                    assemblyName = t.assemblyName.ifBlank { "Assembly-CSharp" },
                    category = res.category,
                    result = res,
                    fieldsSummary = fieldStrs,
                    methodsSummary = methodStrs
                )
            )
        }
        dotNetTypes.forEach { (asmPath, t) ->
            val asmName = asmPath.substringAfterLast('/')
            val mNames = t.methods.map { it.name }
            val fNames = t.fields.map { it.name }
            val res = classifyWithDetails(
                namespace = t.namespace,
                name = t.name,
                assemblyName = asmName,
                methodNames = mNames,
                fieldNames = fNames
            )
            val fieldStrs = t.fields.take(16).map { "${it.typeName} ${it.name}" }
            val methodStrs = t.methods.take(20).map { "${it.name}()" }
            out.add(
                IndexedEntry(
                    displayTitle = t.fullName,
                    assemblyName = asmName,
                    category = res.category,
                    result = res,
                    fieldsSummary = fieldStrs,
                    methodsSummary = methodStrs
                )
            )
        }
        return out
    }

    private fun StringBuilder.appendEntryBlock(e: IndexedEntry) {
        val badge = if (e.result.subTags.isNotEmpty()) {
            " " + e.result.subTags.joinToString(" ") { "`[$it]`" }
        } else ""
        appendLine("### `${e.displayTitle}` `[${e.assemblyName}]`$badge")
        appendLine("- Confidence: **${(e.result.confidence * 100f).toInt()}%** | Matched: `${e.result.matchedFeatures.take(8).joinToString("`, `")}`")
        if (e.fieldsSummary.isNotEmpty()) {
            appendLine("- Fields: ${e.fieldsSummary.take(10).joinToString(", ") { "`$it`" }}")
        }
        if (e.methodsSummary.isNotEmpty()) {
            appendLine("- Methods: ${e.methodsSummary.take(12).joinToString(", ") { "`$it`" }}")
        }
        appendLine()
    }

    fun buildMovementIndexMarkdown(
        restored: Il2CppMetadataRestorer.Il2CppRestoreReport? = null,
        dotNetTypes: List<Pair<String, DotNetPeParser.DotNetTypeInfo>> = emptyList()
    ): String = buildString {
        val stats = UnityTrainingCorpusClassifier.stats()
        val entries = collectEntries(restored, dotNetTypes).filter {
            it.category == ScriptCategory.MOVEMENT ||
                it.result.subTags.contains(UnityTrainingCorpusClassifier.SUBTAG_WASD) ||
                it.result.subTags.contains(UnityTrainingCorpusClassifier.SUBTAG_VR_XR)
        }.sortedByDescending { it.result.confidence }

        val vrEntries = entries.filter { it.result.subTags.contains(UnityTrainingCorpusClassifier.SUBTAG_VR_XR) }
        val wasdEntries = entries.filter { it.result.subTags.contains(UnityTrainingCorpusClassifier.SUBTAG_WASD) }
        val otherMovement = entries.filter {
            !it.result.subTags.contains(UnityTrainingCorpusClassifier.SUBTAG_VR_XR) &&
                !it.result.subTags.contains(UnityTrainingCorpusClassifier.SUBTAG_WASD)
        }

        appendLine("# Movement, Locomotion & Physics Code Index")
        appendLine()
        appendLine("Classified by ByteLab using the local Unity C# training corpus (${stats.sampleCount} scripts, ${stats.vocabularySize} tokens, source: `${stats.sourceMode}`).")
        appendLine()
        appendLine("- **VR / XR Locomotion**: ${vrEntries.size}")
        appendLine("- **WASD / Keyboard-Mouse Movement**: ${wasdEntries.size}")
        appendLine("- **General Movement & Physics**: ${otherMovement.size}")
        appendLine()

        if (vrEntries.isNotEmpty()) {
            appendLine("## VR / XR Locomotion (${vrEntries.size})")
            appendLine()
            vrEntries.take(150).forEach { appendEntryBlock(it) }
        }
        if (wasdEntries.isNotEmpty()) {
            appendLine("## WASD / Keyboard-Mouse Movement (${wasdEntries.size})")
            appendLine()
            wasdEntries.take(150).forEach { appendEntryBlock(it) }
        }
        if (otherMovement.isNotEmpty()) {
            appendLine("## General Movement, Rig & Physics (${otherMovement.size})")
            appendLine()
            otherMovement.take(150).forEach { appendEntryBlock(it) }
        }
        if (entries.isEmpty()) {
            appendLine("_No matching movement classes were recovered from the current metadata slice._")
            appendLine()
            appendLine("Tip: If `global-metadata.dat` is encrypted or obfuscated, check `Unity Assets/Managed Assemblies/` or inspect native `libil2cpp.so` symbols.")
        }
    }

    fun buildNetworkAndP2pIndexMarkdown(
        restored: Il2CppMetadataRestorer.Il2CppRestoreReport? = null,
        dotNetTypes: List<Pair<String, DotNetPeParser.DotNetTypeInfo>> = emptyList()
    ): String = buildString {
        val stats = UnityTrainingCorpusClassifier.stats()
        val entries = collectEntries(restored, dotNetTypes).filter {
            it.category == ScriptCategory.NETWORKING ||
                it.result.subTags.contains(UnityTrainingCorpusClassifier.SUBTAG_P2P) ||
                it.result.subTags.contains(UnityTrainingCorpusClassifier.SUBTAG_MULTIPLAYER) ||
                it.result.subTags.contains(UnityTrainingCorpusClassifier.SUBTAG_UI_MULTIPLAYER)
        }.sortedByDescending { it.result.confidence }

        val p2pEntries = entries.filter { it.result.subTags.contains(UnityTrainingCorpusClassifier.SUBTAG_P2P) }
        val uiMpEntries = entries.filter { it.result.subTags.contains(UnityTrainingCorpusClassifier.SUBTAG_UI_MULTIPLAYER) }
        val managedNet = entries.filter {
            !it.result.subTags.contains(UnityTrainingCorpusClassifier.SUBTAG_P2P) &&
                !it.result.subTags.contains(UnityTrainingCorpusClassifier.SUBTAG_UI_MULTIPLAYER)
        }

        appendLine("# Networking, Multiplayer & Peer-to-Peer (P2P) Index")
        appendLine()
        appendLine("Classified by ByteLab using the local Unity C# training corpus (${stats.sampleCount} scripts, ${stats.vocabularySize} tokens, source: `${stats.sourceMode}`).")
        appendLine()
        appendLine("- **Peer-to-Peer (P2P) / Direct UDP / WebRTC / LAN / NAT Punch**: ${p2pEntries.size}")
        appendLine("- **UI Multiplayer (Lobbies, Room Codes, Scoreboards, Server Browser)**: ${uiMpEntries.size}")
        appendLine("- **Managed / Relay Multiplayer (Photon, Mirror, FishNet, Netcode)**: ${managedNet.size}")
        appendLine()

        if (p2pEntries.isNotEmpty()) {
            appendLine("## Peer-to-Peer (P2P) Transport & Discovery (${p2pEntries.size})")
            appendLine()
            p2pEntries.take(150).forEach { appendEntryBlock(it) }
        }
        if (uiMpEntries.isNotEmpty()) {
            appendLine("## UI Multiplayer (Lobbies, Rooms, Scoreboards) (${uiMpEntries.size})")
            appendLine()
            uiMpEntries.take(150).forEach { appendEntryBlock(it) }
        }
        if (managedNet.isNotEmpty()) {
            appendLine("## General Networking & Relay Multiplayer (${managedNet.size})")
            appendLine()
            managedNet.take(150).forEach { appendEntryBlock(it) }
        }
        if (entries.isEmpty()) {
            appendLine("_No matching networking, P2P, or multiplayer UI classes were recovered from the current metadata slice._")
        }
    }

    fun buildUiIndexMarkdown(
        restored: Il2CppMetadataRestorer.Il2CppRestoreReport? = null,
        dotNetTypes: List<Pair<String, DotNetPeParser.DotNetTypeInfo>> = emptyList()
    ): String = buildString {
        val stats = UnityTrainingCorpusClassifier.stats()
        val entries = collectEntries(restored, dotNetTypes).filter {
            it.category == ScriptCategory.UI_MENUS ||
                it.result.subTags.contains(UnityTrainingCorpusClassifier.SUBTAG_UI) ||
                it.result.subTags.contains(UnityTrainingCorpusClassifier.SUBTAG_UI_MULTIPLAYER)
        }.sortedByDescending { it.result.confidence }

        val mpUi = entries.filter { it.result.subTags.contains(UnityTrainingCorpusClassifier.SUBTAG_UI_MULTIPLAYER) }
        val xrUi = entries.filter { it.result.subTags.contains(UnityTrainingCorpusClassifier.SUBTAG_XR_UI) }
        val toolkitUi = entries.filter { it.result.subTags.contains(UnityTrainingCorpusClassifier.SUBTAG_UI_TOOLKIT) }
        val imguiUi = entries.filter { it.result.subTags.contains(UnityTrainingCorpusClassifier.SUBTAG_IMGUI) }
        val generalUi = entries.filter {
            !it.result.subTags.contains(UnityTrainingCorpusClassifier.SUBTAG_UI_MULTIPLAYER) &&
                !it.result.subTags.contains(UnityTrainingCorpusClassifier.SUBTAG_XR_UI) &&
                !it.result.subTags.contains(UnityTrainingCorpusClassifier.SUBTAG_UI_TOOLKIT) &&
                !it.result.subTags.contains(UnityTrainingCorpusClassifier.SUBTAG_IMGUI)
        }

        appendLine("# UI, Menus, HUD & Multiplayer UI Index")
        appendLine()
        appendLine("Classified by ByteLab using the local Unity C# training corpus (${stats.sampleCount} scripts, ${stats.vocabularySize} tokens, source: `${stats.sourceMode}`).")
        appendLine()
        appendLine("- **Multiplayer UI**: ${mpUi.size}")
        appendLine("- **XR / World-Space UI**: ${xrUi.size}")
        appendLine("- **UI Toolkit (UIDocument / VisualElement)**: ${toolkitUi.size}")
        appendLine("- **IMGUI (OnGUI / GUILayout)**: ${imguiUi.size}")
        appendLine("- **uGUI / Menus / HUD**: ${generalUi.size}")
        appendLine()

        if (mpUi.isNotEmpty()) {
            appendLine("## Multiplayer UI (${mpUi.size})")
            appendLine()
            mpUi.take(120).forEach { appendEntryBlock(it) }
        }
        if (xrUi.isNotEmpty()) {
            appendLine("## XR / World-Space UI (${xrUi.size})")
            appendLine()
            xrUi.take(120).forEach { appendEntryBlock(it) }
        }
        if (toolkitUi.isNotEmpty()) {
            appendLine("## UI Toolkit (${toolkitUi.size})")
            appendLine()
            toolkitUi.take(120).forEach { appendEntryBlock(it) }
        }
        if (imguiUi.isNotEmpty()) {
            appendLine("## IMGUI (${imguiUi.size})")
            appendLine()
            imguiUi.take(120).forEach { appendEntryBlock(it) }
        }
        if (generalUi.isNotEmpty()) {
            appendLine("## uGUI, Menus & HUD (${generalUi.size})")
            appendLine()
            generalUi.take(150).forEach { appendEntryBlock(it) }
        }
        if (entries.isEmpty()) {
            appendLine("_No matching UI classes were recovered from the current metadata slice._")
        }
    }

    fun renderIl2CppTypeAsCs(
        t: Il2CppMetadataRestorer.RestoredType,
        version: Int,
        matchedNativeSymbols: Int,
        relatedStrings: List<String> = emptyList()
    ): String = buildString {
        val result = classifyWithDetails(
            namespace = t.namespace,
            name = t.name,
            assemblyName = t.assemblyName,
            methodNames = t.methods.map { it.name },
            fieldNames = t.fields.map { it.name }
        )

        appendLine("// ==========================================================================")
        appendLine("// ByteLab Unity IL2CPP Decompiler (Metadata v$version)")
        appendLine("// Assembly   : ${t.assemblyName.ifBlank { "Assembly-CSharp" }}")
        append(formatSubTagBanner(result))
        appendLine("// TypeDefIdx : ${t.typeIndex} | Native RVAs matched in libil2cpp.so: $matchedNativeSymbols")
        appendLine("// Provenance : Reconstructed C# declaration & signatures from global-metadata.dat.")
        appendLine("//              IL2CPP compiles C# method bodies to native ARM/x86 machine code.")
        appendLine("// ==========================================================================")
        appendLine()

        val indent: String
        if (t.namespace.isNotBlank()) {
            appendLine("namespace ${t.namespace}")
            appendLine("{")
            indent = "    "
        } else {
            indent = ""
        }

        val isInterface = (t.flags and 0x00000020) != 0
        val isAbstract = (t.flags and 0x00000080) != 0 && !isInterface
        val isSealed = (t.flags and 0x00000100) != 0 && !isInterface
        val vis = when (t.flags and 0x00000007) {
            1, 2 -> "public"
            4, 5 -> "protected"
            else -> "internal"
        }
        val kindWord = if (isInterface) "interface" else "class"
        val mods = listOfNotNull(
            vis,
            if (isAbstract && isSealed) "static" else if (isAbstract) "abstract" else if (isSealed) "sealed" else null,
            kindWord
        ).joinToString(" ")

        val basePart = if (t.parentHint.isNotBlank() && !isInterface) " : ${t.parentHint}" else ""
        appendLine("$indent$mods ${t.name}$basePart")
        appendLine("$indent{")

        if (t.fields.isNotEmpty()) {
            appendLine("$indent    // Fields (${t.fields.size})")
            for (f in t.fields) {
                val fType = f.typeName.ifBlank { "object" }
                appendLine("$indent    public $fType ${f.name}; // TypeIdx: ${f.typeIndex}, Token: 0x${Integer.toHexString(f.token).uppercase(Locale.US)}")
            }
            appendLine()
        }

        if (t.properties.isNotEmpty()) {
            appendLine("$indent    // Properties (${t.properties.size})")
            for (p in t.properties) {
                appendLine("$indent    public object $p { get; set; }")
            }
            appendLine()
        }

        if (t.methods.isNotEmpty()) {
            appendLine("$indent    // Methods (${t.methods.size})")
            for (m in t.methods) {
                val rvaPart = m.rvaHex?.let { " | RVA: $it" } ?: ""
                val isStatic = (m.flags and 0x0010) != 0
                val isPublic = (m.flags and 0x0007) == 0x0006
                val isVirtual = (m.flags and 0x0040) != 0 && !isStatic
                val mMods = listOfNotNull(
                    if (isPublic) "public" else "private",
                    if (isStatic) "static" else null,
                    if (isVirtual) "virtual" else null
                ).joinToString(" ")
                val retType = m.returnTypeHint.ifBlank { "void" }
                val sigParams = if (m.params.isNotEmpty()) {
                    m.params.mapIndexed { idx, pName ->
                        "object ${pName.ifBlank { "arg$idx" }}"
                    }.joinToString(", ")
                } else {
                    (0 until m.paramCount).joinToString(", ") { "object arg$it" }
                }
                appendLine("$indent    // Token: 0x${Integer.toHexString(m.token).uppercase(Locale.US)}$rvaPart")
                appendLine("$indent    $mMods $retType ${m.name}($sigParams)")
                appendLine("$indent    {")
                if (m.rvaHex != null) {
                    appendLine("$indent        // Native ARM/x86 body located at libil2cpp.so + ${m.rvaHex}")
                } else {
                    appendLine("$indent        // Compiled AOT native method (inspect libil2cpp.so for machine code)")
                }
                appendLine("$indent    }")
                appendLine()
            }
        }

        if (relatedStrings.isNotEmpty()) {
            appendLine("$indent    // Related Metadata String Literals")
            relatedStrings.take(24).forEach { s ->
                appendLine("$indent    //   \"${s.replace("\n", "\\n").replace("\r", "\\r").take(140)}\"")
            }
        }

        appendLine("$indent}")
        if (t.namespace.isNotBlank()) {
            appendLine("}")
        }
    }
}
