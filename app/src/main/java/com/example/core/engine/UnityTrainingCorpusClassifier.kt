package com.example.core.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale
import kotlin.math.ln
import kotlin.math.min

/**
 * Deterministic, offline TF-IDF feature-profile classifier trained directly at runtime
 * from the bundled Unity C# reference scripts in `assets/training_corpus/`.
 *
 * Pure JVM Kotlin (no Android SDK imports) so Android, Desktop, and JUnit all run the
 * exact same classifier and training corpus.
 */
object UnityTrainingCorpusClassifier {

    const val SUBTAG_WASD = "WASD"
    const val SUBTAG_VR_XR = "VR/XR"
    const val SUBTAG_P2P = "P2P"
    const val SUBTAG_MULTIPLAYER = "MULTIPLAYER"
    const val SUBTAG_UI = "UI"
    const val SUBTAG_UI_MULTIPLAYER = "UI+MULTIPLAYER"
    const val SUBTAG_UGUI = "uGUI"
    const val SUBTAG_UI_TOOLKIT = "UI Toolkit"
    const val SUBTAG_IMGUI = "IMGUI"
    const val SUBTAG_XR_UI = "XR UI"

    @Serializable
    data class CorpusManifest(
        val corpusVersion: String = "1.0.0",
        val engine: String = "",
        val description: String = "",
        val samples: List<CorpusSampleEntry> = emptyList()
    )

    @Serializable
    data class CorpusSampleEntry(
        val path: String,
        val category: String,
        val subTags: List<String> = emptyList()
    )

    data class CorpusStats(
        val sampleCount: Int,
        val vocabularySize: Int,
        val corpusVersion: String,
        val sourceMode: String,
        val subTagCounts: Map<String, Int>
    )

    data class ClassificationResult(
        val category: UnityScriptOrganizer.ScriptCategory,
        val confidence: Float,
        val subTags: List<String>,
        val matchedFeatures: List<String>,
        val scoresByCategory: Map<String, Double>
    )

    private data class TrainedModel(
        val stats: CorpusStats,
        val idf: Map<String, Double>,
        val categoryFeatureWeights: Map<UnityScriptOrganizer.ScriptCategory, Map<String, Double>>,
        val subTagFeatureWeights: Map<String, Map<String, Double>>,
        val categoryNorms: Map<UnityScriptOrganizer.ScriptCategory, Double>,
        val subTagNorms: Map<String, Double>
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val lock = Any()

    @Volatile
    private var assetReader: ((String) -> String?)? = null

    @Volatile
    private var cachedModel: TrainedModel? = null

    private val IDENT_REGEX = Regex("""[A-Za-z_][A-Za-z0-9_]{1,}""")
    private val QUOTED_REGEX = Regex(""""([^"\r\n]{2,64})"""")
    private val CAMEL_SPLIT_REGEX = Regex("""(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])|_""")
    private val LINE_COMMENT_REGEX = Regex("""//[^\r\n]*""")
    private val BLOCK_COMMENT_REGEX = Regex("""/\*[\s\S]*?\*/""")

    private val STOP_WORDS = setOf(
        "using", "namespace", "public", "private", "protected", "internal", "static",
        "readonly", "const", "class", "struct", "interface", "enum", "void", "bool",
        "boolean", "int", "uint", "long", "ulong", "float", "double", "byte", "char",
        "string", "object", "var", "new", "return", "true", "false", "null", "this",
        "base", "if", "else", "for", "foreach", "while", "switch", "case", "break",
        "continue", "in", "out", "ref", "override", "virtual", "abstract", "sealed",
        "unityengine", "system", "collections", "generic", "monobehaviour", "gameobject",
        "transform", "vector2", "vector3", "quaternion", "mathf", "time", "deltatime",
        "debug", "log", "position", "rotation", "local", "active", "setactive", "getcomponent",
        "awake", "start", "update", "lateupdate", "onenable", "ondestroy", "value", "name",
        "text", "count", "length", "size", "index", "data", "bytes", "payload", "buffer",
        "list", "dictionary", "queue", "action", "training", "example", "net", "bytelab",
        "enabled", "visible", "current", "default", "temp", "result", "error", "info"
    )

    // High-precision domain marker overrides to catch sparse IL2CPP types (few fields/methods)
    private val WASD_STRONG_MARKERS = setOf(
        "wasd", "keycode", "getaxis", "getaxisraw", "getkey", "getkeydown", "mouselook",
        "mousesensitivity", "mousex", "mousey", "horizontal", "vertical", "inputaction",
        "inputactionreference", "playerinput", "charactercontroller", "sprintspeed",
        "walkspeed", "crouchspeed", "keyboardinput", "dashkey", "jumpkey", "coyotetimer",
        "leftshift", "leftcontrol", "space"
    )

    private val VR_XR_STRONG_MARKERS = setOf(
        "xrnode", "xr", "openxr", "xrorigin", "xrrig", "vrrig", "inputdevices", "commonusages",
        "primary2daxis", "gripbutton", "triggerbutton", "thumbstick", "ovrinput", "ovrcamerarig",
        "steamvr", "handfollower", "headcollider", "lefthand", "righthand", "lefthandtransform",
        "righthandtransform", "lefthandanchor", "righthandanchor", "centereyeanchor",
        "snapturn", "smoothturn", "teleport", "maxarmlength", "unclipdistance", "gorillalocomotion",
        "gtplayer", "gorillatag", "armswing", "locomotionenabledlayers", "trackingspace",
        "headset", "comfortvignette", "haptics", "vr", "wristmenu", "diegetichud"
    )

    private val P2P_STRONG_MARKERS = setOf(
        "p2p", "peertopeer", "peer", "peers", "netpeer", "netmanager", "litenetlib", "ineteventlistener",
        "webrtc", "rtcpeerconnection", "rtcdatachannel", "rtcsessiondescription", "icecandidate",
        "iceserver", "stun", "turn", "sdp", "sdpoffer", "sdpanswer", "signaling", "udpclient",
        "udpsocket", "tcplistener", "ipendpoint", "holepunch", "punch", "natpunch", "nattraversal",
        "nattype", "lanbroadcast", "landiscovery", "broadcastport", "multicast", "rendezvous",
        "steamnetworkingsockets", "steamnetworkingmessages", "acceptp2psessionwithuser",
        "onlineservices", "eos", "sendeos", "hostmigration", "migratehost", "electnewhost",
        "peertable", "peerid", "enet", "lidgren", "raknet", "directconnect", "directpeer",
        "directip", "reliableordered", "connecttopeer", "relayfallback", "disconnectpeer"
    )

    private val NETWORK_GENERAL_MARKERS = setOf(
        "photon", "pun", "fusion", "mirror", "fishnet", "netcode", "network", "multiplayer",
        "lobby", "room", "roomcode", "matchmaking", "rpc", "syncvar", "playfab", "voice",
        "server", "client", "socket", "websocket", "packet", "session", "connect", "disconnect",
        "ownership", "authority", "replicate", "ping", "region", "party", "presence",
        "serverbrowser", "serverlist", "mothership"
    )

    private val UGUI_STRONG_MARKERS = setOf(
        "canvas", "canvasscaler", "canvasgroup", "graphicraycaster", "recttransform",
        "eventsystem", "tmp_text", "tmpro", "tmp_inputfield", "tmp_dropdown", "scrollrect",
        "button", "slider", "toggle", "dropdown", "image", "onclick", "onvaluechanged"
    )

    private val UI_TOOLKIT_STRONG_MARKERS = setOf(
        "uielements", "uidocument", "visualelement", "rootvisualelement", "clickevent",
        "sliderint", "dropdownfield", "registercallback", "uss", "uxml"
    )

    private val IMGUI_STRONG_MARKERS = setOf(
        "ongui", "guilayout", "dragwindow", "imgui", "windowrect"
    )

    private val XR_UI_STRONG_MARKERS = setOf(
        "worldspace", "trackeddevicegraphicraycaster", "xrrayinteractor", "wristmenu",
        "laserpointer", "diegetichud", "watchcanvas", "followheadset"
    )

    private val UI_MULTIPLAYER_STRONG_MARKERS = setOf(
        "lobbyui", "lobbypanel", "lobbycanvas", "roomlist", "roomcode", "roomnamelabel",
        "serverbrowser", "serverlist", "scoreboard", "leaderboard", "playerlist",
        "playerrow", "matchmaking", "kickvote", "muteplayer", "reportplayer",
        "hostlobby", "joinlobby", "readytoggle", "joinbycode", "directpeerconnect",
        "connectionstatus", "pingindicator", "teamfilter", "leaveroom", "regiondropdown"
    )

    private val UI_GENERAL_NAME_MARKERS = setOf(
        "ui", "hud", "menu", "panel", "dialog", "modal", "screen", "canvas", "popup",
        "toast", "banner", "widget", "label", "tooltip", "settings", "options",
        "scoreboard", "leaderboard", "browser", "overlay", "uidocument", "keyboard",
        "terminal", "computer"
    )

    /**
     * Registers a platform asset reader (e.g. Android `AssetManager.open(path)`).
     * Calling this resets the cached model so the next classification trains from the reader.
     */
    fun registerAssetReader(reader: (String) -> String?) {
        synchronized(lock) {
            assetReader = reader
            cachedModel = null
        }
    }

    /**
     * Forces a fresh load and training pass from `training_corpus/`.
     */
    fun preload() {
        ensureModel()
    }

    fun stats(): CorpusStats = ensureModel().stats

    fun classify(
        namespace: String,
        name: String,
        assemblyName: String = "",
        methodNames: List<String> = emptyList(),
        fieldNames: List<String> = emptyList(),
        extraHints: List<String> = emptyList()
    ): ClassificationResult {
        if (UnityScriptOrganizer.isFrameworkOrThirdParty(namespace, assemblyName)) {
            return ClassificationResult(
                category = UnityScriptOrganizer.ScriptCategory.ENGINE_THIRD_PARTY,
                confidence = 0.99f,
                subTags = emptyList(),
                matchedFeatures = listOf("framework:${namespace.ifBlank { assemblyName }}"),
                scoresByCategory = mapOf(UnityScriptOrganizer.ScriptCategory.ENGINE_THIRD_PARTY.name to 1.0)
            )
        }

        val model = ensureModel()
        val fullNameLow = "$namespace.$name".lowercase(Locale.US)
        val nameLow = name.lowercase(Locale.US)
        val docText = buildString {
            append(namespace).append(' ')
            append(name).append(' ')
            methodNames.forEach { append(it).append(' ') }
            fieldNames.forEach { append(it).append(' ') }
            extraHints.forEach { append(it).append(' ') }
        }
        val queryCounts = extractTokens(docText, isSourceCode = false)
        val tokens = queryCounts.keys
        val rawLowerCompact = docText.lowercase(Locale.US)

        // 1. Score every category using TF-IDF cosine-weighted overlap against the trained corpus
        val catScores = LinkedHashMap<UnityScriptOrganizer.ScriptCategory, Double>()
        val catMatches = LinkedHashMap<UnityScriptOrganizer.ScriptCategory, List<String>>()

        for (cat in UnityScriptOrganizer.ScriptCategory.entries) {
            if (cat == UnityScriptOrganizer.ScriptCategory.ENGINE_THIRD_PARTY) continue
            val weights = model.categoryFeatureWeights[cat].orEmpty()
            val norm = model.categoryNorms[cat] ?: 1.0
            var dot = 0.0
            val hits = ArrayList<Pair<String, Double>>()
            for ((tok, cnt) in queryCounts) {
                val w = weights[tok] ?: continue
                val idf = model.idf[tok] ?: 1.0
                val contrib = (1.0 + ln(cnt.toDouble())) * idf * w
                dot += contrib
                hits.add(tok to contrib)
            }
            val score = if (norm > 0.0) dot / norm else 0.0
            catScores[cat] = score
            catMatches[cat] = hits.sortedByDescending { it.second }.take(6).map { it.first }
        }

        // 2. Score sub-tags directly from the trained corpus + strong API markers
        val subTagScores = LinkedHashMap<String, Double>()
        val subTagHits = LinkedHashMap<String, LinkedHashSet<String>>()
        for ((tag, weights) in model.subTagFeatureWeights) {
            val norm = model.subTagNorms[tag] ?: 1.0
            var dot = 0.0
            val hits = LinkedHashSet<String>()
            for ((tok, cnt) in queryCounts) {
                val w = weights[tok] ?: continue
                val idf = model.idf[tok] ?: 1.0
                dot += (1.0 + ln(cnt.toDouble())) * idf * w
                hits.add(tok)
            }
            if (dot > 0.0 && norm > 0.0) {
                subTagScores[tag] = dot / norm
                subTagHits[tag] = hits
            }
        }

        // Detect deterministic strong markers on tokens and compact substrings
        val wasdHits = findStrongHits(tokens, rawLowerCompact, WASD_STRONG_MARKERS)
        val vrHits = findStrongHits(tokens, rawLowerCompact, VR_XR_STRONG_MARKERS)
        val p2pHits = findStrongHits(tokens, rawLowerCompact, P2P_STRONG_MARKERS)
        val netHits = findStrongHits(tokens, rawLowerCompact, NETWORK_GENERAL_MARKERS)
        val uguiHits = findStrongHits(tokens, rawLowerCompact, UGUI_STRONG_MARKERS)
        val uitoolkitHits = findStrongHits(tokens, rawLowerCompact, UI_TOOLKIT_STRONG_MARKERS)
        val imguiHits = findStrongHits(tokens, rawLowerCompact, IMGUI_STRONG_MARKERS)
        val xrUiHits = findStrongHits(tokens, rawLowerCompact, XR_UI_STRONG_MARKERS)
        val uiMpHits = findStrongHits(tokens, rawLowerCompact, UI_MULTIPLAYER_STRONG_MARKERS)
        val uiNameHits = findStrongHits(tokens, nameLow, UI_GENERAL_NAME_MARKERS)

        // Apply calibrated domain boosts to complement TF-IDF on sparse metadata types
        val hasUiSignal = uguiHits.isNotEmpty() || uitoolkitHits.isNotEmpty() ||
            imguiHits.isNotEmpty() || xrUiHits.isNotEmpty() || uiNameHits.isNotEmpty() ||
            uiMpHits.isNotEmpty() || namespace.lowercase(Locale.US).contains(".ui")
        val hasNetSignal = p2pHits.isNotEmpty() || netHits.isNotEmpty() ||
            nameLow.contains("network") || nameLow.contains("multiplayer") ||
            nameLow.contains("photon") || nameLow.contains("mirror") || nameLow.contains("lobby")
        val hasMoveSignal = wasdHits.isNotEmpty() || vrHits.isNotEmpty() ||
            nameLow.contains("movement") || nameLow.contains("locomot") ||
            nameLow.contains("playercontroller") || nameLow.contains("mover") ||
            nameLow.contains("motor") || nameLow.contains("climb") ||
            nameLow.contains("teleport") || nameLow.contains("snapturn")

        fun boost(cat: UnityScriptOrganizer.ScriptCategory, amount: Double) {
            catScores[cat] = (catScores[cat] ?: 0.0) + amount
        }

        if (wasdHits.isNotEmpty()) boost(UnityScriptOrganizer.ScriptCategory.MOVEMENT, 0.35 * min(wasdHits.size, 4))
        if (vrHits.isNotEmpty()) boost(UnityScriptOrganizer.ScriptCategory.MOVEMENT, 0.40 * min(vrHits.size, 4))
        if (hasMoveSignal) boost(UnityScriptOrganizer.ScriptCategory.MOVEMENT, 0.25)

        if (p2pHits.isNotEmpty()) boost(UnityScriptOrganizer.ScriptCategory.NETWORKING, 0.50 * min(p2pHits.size, 4))
        if (netHits.isNotEmpty()) boost(UnityScriptOrganizer.ScriptCategory.NETWORKING, 0.28 * min(netHits.size, 4))

        if (uitoolkitHits.isNotEmpty()) boost(UnityScriptOrganizer.ScriptCategory.UI_MENUS, 0.48 * min(uitoolkitHits.size, 3))
        if (imguiHits.isNotEmpty()) boost(UnityScriptOrganizer.ScriptCategory.UI_MENUS, 0.48 * min(imguiHits.size, 3))
        if (uguiHits.isNotEmpty()) boost(UnityScriptOrganizer.ScriptCategory.UI_MENUS, 0.24 * min(uguiHits.size, 4))
        if (uiNameHits.isNotEmpty()) boost(UnityScriptOrganizer.ScriptCategory.UI_MENUS, 0.42)
        if (uiMpHits.isNotEmpty()) {
            boost(UnityScriptOrganizer.ScriptCategory.UI_MENUS, 0.55)
            boost(UnityScriptOrganizer.ScriptCategory.NETWORKING, 0.30)
        }

        // Handle UI + Multiplayer classes cleanly: UI classes that manage lobbies/rooms/scoreboards
        // stay in UI_MENUS when their type clearly looks like a UI panel/screen/menu, otherwise NETWORKING.
        val isClearlyUiType = nameLow.endsWith("ui") || nameLow.contains("panel") ||
            nameLow.contains("menu") || nameLow.contains("screen") || nameLow.contains("canvas") ||
            nameLow.contains("scoreboard") || nameLow.contains("leaderboard") ||
            nameLow.contains("hud") || nameLow.contains("dialog") || nameLow.contains("browser") ||
            uitoolkitHits.isNotEmpty() || imguiHits.isNotEmpty() ||
            (xrUiHits.isNotEmpty() && !nameLow.contains("locomot") && !nameLow.contains("rig"))
        if (isClearlyUiType && hasUiSignal && !nameLow.contains("locomot")) {
            boost(UnityScriptOrganizer.ScriptCategory.UI_MENUS, 0.65)
        }

        // Strong P2P transport/manager class boost so P2P networking isn't swallowed by generic gameplay
        val isClearlyNetType = nameLow.contains("p2p") || nameLow.contains("peer") ||
            nameLow.contains("webrtc") || nameLow.contains("litenet") ||
            nameLow.contains("holepunch") || nameLow.contains("udp") ||
            nameLow.contains("hostmigration") || nameLow.contains("network") ||
            nameLow.contains("photon") || nameLow.contains("mirror") || nameLow.contains("fishnet")
        if (isClearlyNetType && !isClearlyUiType) {
            boost(UnityScriptOrganizer.ScriptCategory.NETWORKING, 0.60)
        }

        // Resolve sub-tags
        val resolvedTags = LinkedHashSet<String>()
        val isVrMovement = vrHits.isNotEmpty() && (hasMoveSignal || (subTagScores[SUBTAG_VR_XR] ?: 0.0) >= 0.45)
        val isWasdMovement = wasdHits.isNotEmpty() && (hasMoveSignal || (subTagScores[SUBTAG_WASD] ?: 0.0) >= 0.45)
        if (isVrMovement || (xrUiHits.isNotEmpty() && nameLow.contains("vr"))) {
            resolvedTags.add(SUBTAG_VR_XR)
        }
        if (isWasdMovement) {
            resolvedTags.add(SUBTAG_WASD)
        }
        val isP2p = p2pHits.isNotEmpty() ||
            ((subTagScores[SUBTAG_P2P] ?: 0.0) >= 0.62 && hasNetSignal)
        if (isP2p) {
            resolvedTags.add(SUBTAG_P2P)
            resolvedTags.add(SUBTAG_MULTIPLAYER)
        } else if (hasNetSignal || uiMpHits.isNotEmpty()) {
            resolvedTags.add(SUBTAG_MULTIPLAYER)
        }

        if (uguiHits.isNotEmpty() || (isClearlyUiType && uitoolkitHits.isEmpty() && imguiHits.isEmpty())) {
            resolvedTags.add(SUBTAG_UI)
            if (uguiHits.isNotEmpty()) resolvedTags.add(SUBTAG_UGUI)
        }
        if (uitoolkitHits.isNotEmpty()) {
            resolvedTags.add(SUBTAG_UI)
            resolvedTags.add(SUBTAG_UI_TOOLKIT)
        }
        if (imguiHits.isNotEmpty()) {
            resolvedTags.add(SUBTAG_UI)
            resolvedTags.add(SUBTAG_IMGUI)
        }
        if (xrUiHits.isNotEmpty()) {
            resolvedTags.add(SUBTAG_UI)
            resolvedTags.add(SUBTAG_XR_UI)
        }
        if (uiNameHits.isNotEmpty() || uiMpHits.isNotEmpty()) {
            resolvedTags.add(SUBTAG_UI)
        }
        val isUiMultiplayer = (resolvedTags.contains(SUBTAG_UI) && (resolvedTags.contains(SUBTAG_MULTIPLAYER) || uiMpHits.isNotEmpty())) ||
            uiMpHits.isNotEmpty()
        if (isUiMultiplayer) {
            resolvedTags.add(SUBTAG_UI)
            resolvedTags.add(SUBTAG_MULTIPLAYER)
            resolvedTags.add(SUBTAG_UI_MULTIPLAYER)
        }

        // Choose winning category
        val sortedCats = catScores.entries.sortedByDescending { it.value }
        val top = sortedCats.firstOrNull()
        val runnerUp = sortedCats.getOrNull(1)
        val bestCat = when {
            top == null || top.value < 0.08 -> UnityScriptOrganizer.ScriptCategory.CORE_GAME
            else -> top.key
        }

        val confidence = if (top == null || top.value <= 0.0) {
            0.35f
        } else {
            val margin = (top.value - (runnerUp?.value ?: 0.0)).coerceAtLeast(0.0)
            val norm = (top.value / (top.value + 0.85)).coerceIn(0.0, 1.0)
            (0.45 + 0.35 * norm + 0.20 * (margin / (top.value + 0.2))).toFloat().coerceIn(0.35f, 0.99f)
        }

        // Build readable matched feature evidence
        val evidence = LinkedHashSet<String>()
        vrHits.take(4).forEach { evidence.add("vr:$it") }
        wasdHits.take(4).forEach { evidence.add("wasd:$it") }
        p2pHits.take(4).forEach { evidence.add("p2p:$it") }
        uiMpHits.take(3).forEach { evidence.add("ui-mp:$it") }
        uitoolkitHits.take(2).forEach { evidence.add("uitk:$it") }
        imguiHits.take(2).forEach { evidence.add("imgui:$it") }
        xrUiHits.take(2).forEach { evidence.add("xrui:$it") }
        uguiHits.take(2).forEach { evidence.add("ugui:$it") }
        catMatches[bestCat].orEmpty().take(5).forEach { tok ->
            if (evidence.size < 10) evidence.add("corpus:$tok")
        }
        if (evidence.isEmpty() && fullNameLow.isNotBlank()) {
            evidence.add("default")
        }

        return ClassificationResult(
            category = bestCat,
            confidence = confidence,
            subTags = resolvedTags.toList(),
            matchedFeatures = evidence.toList(),
            scoresByCategory = catScores.mapKeys { it.key.name }
        )
    }

    private fun findStrongHits(tokens: Set<String>, rawLow: String, markers: Set<String>): List<String> {
        val hits = LinkedHashSet<String>()
        for (m in markers) {
            if (m in tokens) {
                hits.add(m)
            } else if (m.length >= 6 && rawLow.contains(m)) {
                hits.add(m)
            }
        }
        return hits.toList()
    }

    private fun ensureModel(): TrainedModel {
        cachedModel?.let { return it }
        synchronized(lock) {
            cachedModel?.let { return it }
            val built = buildModelFromCorpus()
            cachedModel = built
            return built
        }
    }

    private fun buildModelFromCorpus(): TrainedModel {
        val (manifestText, sourceMode) = loadTextWithMode("training_corpus/manifest.json")
        val manifest = if (!manifestText.isNullOrBlank()) {
            runCatching { json.decodeFromString<CorpusManifest>(manifestText) }.getOrNull()
        } else null

        data class LoadedDoc(
            val category: UnityScriptOrganizer.ScriptCategory,
            val subTags: List<String>,
            val tokenCounts: Map<String, Int>
        )

        val docs = ArrayList<LoadedDoc>()
        if (manifest != null) {
            for (sample in manifest.samples) {
                val cat = runCatching {
                    UnityScriptOrganizer.ScriptCategory.valueOf(sample.category)
                }.getOrNull() ?: continue
                val (code, _) = loadTextWithMode("training_corpus/${sample.path}")
                if (code.isNullOrBlank()) continue
                val counts = extractTokens(code, isSourceCode = true)
                if (counts.isNotEmpty()) {
                    docs.add(LoadedDoc(cat, sample.subTags, counts))
                }
            }
        }

        // Fallback seed corpus only if external asset files are genuinely unavailable
        val effectiveMode = if (docs.isNotEmpty()) sourceMode else "built-in-fallback"
        if (docs.isEmpty()) {
            docs.addAll(builtInSeedDocs().map { (c, tags, txt) ->
                LoadedDoc(c, tags, extractTokens(txt, isSourceCode = false))
            })
        }

        // Compute document frequency & IDF
        val df = HashMap<String, Int>()
        for (doc in docs) {
            for (tok in doc.tokenCounts.keys) {
                df[tok] = (df[tok] ?: 0) + 1
            }
        }
        val n = docs.size.toDouble()
        val idf = HashMap<String, Double>(df.size)
        for ((tok, docFreq) in df) {
            idf[tok] = ln((n + 1.0) / (docFreq + 1.0)) + 1.0
        }

        // Aggregate TF-IDF profiles per Category and per Sub-tag
        val catVecs = HashMap<UnityScriptOrganizer.ScriptCategory, HashMap<String, Double>>()
        val tagVecs = HashMap<String, HashMap<String, Double>>()
        val subTagCounts = LinkedHashMap<String, Int>()

        for (doc in docs) {
            val cv = catVecs.getOrPut(doc.category) { HashMap() }
            for ((tok, cnt) in doc.tokenCounts) {
                val w = (1.0 + ln(cnt.toDouble())) * (idf[tok] ?: 1.0)
                cv[tok] = (cv[tok] ?: 0.0) + w
            }
            for (tag in doc.subTags) {
                subTagCounts[tag] = (subTagCounts[tag] ?: 0) + 1
                val tv = tagVecs.getOrPut(tag) { HashMap() }
                for ((tok, cnt) in doc.tokenCounts) {
                    val w = (1.0 + ln(cnt.toDouble())) * (idf[tok] ?: 1.0)
                    tv[tok] = (tv[tok] ?: 0.0) + w
                }
            }
        }

        val catNorms = catVecs.mapValues { (_, vec) ->
            kotlin.math.sqrt(vec.values.sumOf { it * it }).coerceAtLeast(1.0)
        }
        val tagNorms = tagVecs.mapValues { (_, vec) ->
            kotlin.math.sqrt(vec.values.sumOf { it * it }).coerceAtLeast(1.0)
        }

        return TrainedModel(
            stats = CorpusStats(
                sampleCount = docs.size,
                vocabularySize = idf.size,
                corpusVersion = manifest?.corpusVersion ?: "fallback",
                sourceMode = effectiveMode,
                subTagCounts = subTagCounts
            ),
            idf = idf,
            categoryFeatureWeights = catVecs,
            subTagFeatureWeights = tagVecs,
            categoryNorms = catNorms,
            subTagNorms = tagNorms
        )
    }

    private fun loadTextWithMode(relPath: String): Pair<String?, String> {
        assetReader?.let { reader ->
            val fromAsset = runCatching { reader(relPath) }.getOrNull()
            if (!fromAsset.isNullOrBlank()) return fromAsset to "android-assets"
        }
        val fromClasspath = runCatching {
            UnityTrainingCorpusClassifier::class.java.classLoader
                ?.getResourceAsStream(relPath)
                ?.bufferedReader(Charsets.UTF_8)
                ?.use { it.readText() }
        }.getOrNull()
        if (!fromClasspath.isNullOrBlank()) return fromClasspath to "classpath-resources"

        val candidates = listOf(
            File("app/src/main/assets/$relPath"),
            File("src/main/assets/$relPath"),
            File("../app/src/main/assets/$relPath")
        )
        for (file in candidates) {
            if (file.exists() && file.isFile) {
                val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
                if (!text.isNullOrBlank()) return text to "filesystem-assets"
            }
        }
        return null to "missing"
    }

    internal fun extractTokens(input: String, isSourceCode: Boolean): Map<String, Int> {
        val cleaned = if (isSourceCode) {
            input.replace(BLOCK_COMMENT_REGEX, " ").replace(LINE_COMMENT_REGEX, " ")
        } else {
            input
        }
        val counts = HashMap<String, Int>()
        fun addTok(raw: String) {
            val low = raw.lowercase(Locale.US)
            if (low.length < 2 || low in STOP_WORDS) return
            if (low.all { it.isDigit() }) return
            counts[low] = (counts[low] ?: 0) + 1
        }
        for (m in IDENT_REGEX.findAll(cleaned)) {
            val full = m.value
            addTok(full)
            val parts = full.split(CAMEL_SPLIT_REGEX)
            if (parts.size > 1) {
                for (p in parts) addTok(p)
            }
        }
        for (m in QUOTED_REGEX.findAll(cleaned)) {
            val literal = m.groupValues[1].trim()
            if (literal.length in 2..40) {
                for (im in IDENT_REGEX.findAll(literal)) {
                    addTok(im.value)
                }
            }
        }
        return counts
    }

    private fun builtInSeedDocs(): List<Triple<UnityScriptOrganizer.ScriptCategory, List<String>, String>> = listOf(
        Triple(UnityScriptOrganizer.ScriptCategory.MOVEMENT, listOf(SUBTAG_WASD),
            "FirstPersonWasdController CharacterController Move KeyCode W A S D Horizontal Vertical MouseX MouseY InputAction sprint crouch jump gravity"),
        Triple(UnityScriptOrganizer.ScriptCategory.MOVEMENT, listOf(SUBTAG_VR_XR),
            "XrLocomotionRig XRNode InputDevices CommonUsages primary2DAxis gripButton triggerButton OVRInput snapTurn smoothTurn teleport handFollower headCollider maxArmLength"),
        Triple(UnityScriptOrganizer.ScriptCategory.NETWORKING, listOf(SUBTAG_P2P, SUBTAG_MULTIPLAYER),
            "LiteNetLib NetManager NetPeer WebRTC RTCPeerConnection RTCDataChannel STUN TURN IceCandidate UdpClient TcpListener HolePunch NAT traversal LAN broadcast SteamNetworkingSockets EOS P2P HostMigration"),
        Triple(UnityScriptOrganizer.ScriptCategory.UI_MENUS, listOf(SUBTAG_UI, SUBTAG_UGUI, SUBTAG_MULTIPLAYER, SUBTAG_UI_MULTIPLAYER),
            "MultiplayerLobbyUi Canvas Button TMP_Text Scoreboard PlayerList RoomCodeJoinPanel ServerBrowser Matchmaking KickVote MutePlayer PingIndicator"),
        Triple(UnityScriptOrganizer.ScriptCategory.UI_MENUS, listOf(SUBTAG_UI, SUBTAG_UI_TOOLKIT),
            "UiToolkitSettingsDocument UIDocument VisualElement rootVisualElement RegisterCallback ClickEvent DropdownField"),
        Triple(UnityScriptOrganizer.ScriptCategory.UI_MENUS, listOf(SUBTAG_UI, SUBTAG_IMGUI),
            "DebugImguiOverlay OnGUI GUILayout DragWindow"),
        Triple(UnityScriptOrganizer.ScriptCategory.GAMEPLAY, emptyList(),
            "TagGameModeManager RoundTimer SpawnPoints Health Damage Score Checkpoint CosmeticEquip"),
        Triple(UnityScriptOrganizer.ScriptCategory.CAMERA_AUDIO_VFX, emptyList(),
            "CameraAudioVfxRig Camera fieldOfView AudioSource AudioMixer AudioClip ParticleSystem Animator TrailRenderer")
    )
}
