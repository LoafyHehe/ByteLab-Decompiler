package com.example

import android.app.Application
import com.example.core.diagnostics.CrashReporter
import com.example.core.engine.CacheManager
import com.example.core.engine.ReferenceCorpusManager
import com.example.core.engine.ResourceManager
import com.example.core.engine.SourceReconstructionEngine
import com.example.core.engine.UnityTrainingCorpusClassifier
import com.example.core.engine.WorkspacePaths
import com.example.core.integration.ShizukuAccessManager
import com.example.core.sandbox.SandboxManager
import com.example.core.security.AndroidAssetThreatModuleSource
import com.example.core.security.MalwareAnalysisEngine
import com.example.core.security.ThreatDatabaseRepository
import com.example.core.updater.GitHubUpdateManager
import com.example.data.ByteLabDatabase
import com.example.data.ByteLabRepository

/**
 * Application subclass wiring ByteLab's adaptive memory manager,
 * threat intelligence repository, security sandbox, GitHub updater, and optional Shizuku layer.
 */
class ByteLabApp : Application() {

    lateinit var cacheManager: CacheManager
        private set
    lateinit var resourceManager: ResourceManager
        private set
    lateinit var corpusManager: ReferenceCorpusManager
        private set
    lateinit var engine: SourceReconstructionEngine
        private set
    lateinit var repository: ByteLabRepository
        private set
    lateinit var shizukuManager: ShizukuAccessManager
        private set
    lateinit var threatDatabase: ThreatDatabaseRepository
        private set
    lateinit var malwareEngine: MalwareAnalysisEngine
        private set
    lateinit var sandboxManager: SandboxManager
        private set
    lateinit var updateManager: GitHubUpdateManager
        private set

    override fun onCreate() {
        super.onCreate()
        CrashReporter.install(this)
        cacheManager = CacheManager(spillDir = WorkspacePaths.spillCacheDir(cacheDir))
        resourceManager = ResourceManager(context = this, cacheManager = cacheManager)
        corpusManager = ReferenceCorpusManager(context = this)
        UnityTrainingCorpusClassifier.registerAssetReader { relPath ->
            assets.open(relPath).bufferedReader(Charsets.UTF_8).use { it.readText() }
        }
        engine = SourceReconstructionEngine(
            context = this,
            cacheManager = cacheManager,
            resourceManager = resourceManager,
            corpusManager = corpusManager
        )
        val db = ByteLabDatabase.getInstance(this)
        repository = ByteLabRepository(db.byteLabDao())
        shizukuManager = ShizukuAccessManager(context = this)
        shizukuManager.register()
        threatDatabase = ThreatDatabaseRepository(AndroidAssetThreatModuleSource(this))
        malwareEngine = MalwareAnalysisEngine(threatDatabase)
        sandboxManager = SandboxManager(this)
        updateManager = GitHubUpdateManager(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::resourceManager.isInitialized) {
            resourceManager.onTrimMemory(level)
        }
        if (::corpusManager.isInitialized && level >= TRIM_MEMORY_BACKGROUND) {
            corpusManager.releaseCache()
        }
        if (::threatDatabase.isInitialized && level >= TRIM_MEMORY_BACKGROUND) {
            threatDatabase.releaseCache()
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        if (::resourceManager.isInitialized) {
            resourceManager.onLowMemory()
        }
        if (::corpusManager.isInitialized) {
            corpusManager.releaseCache()
        }
        if (::threatDatabase.isInitialized) {
            threatDatabase.releaseCache()
        }
    }
}
