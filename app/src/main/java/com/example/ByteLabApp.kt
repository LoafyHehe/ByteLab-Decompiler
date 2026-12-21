package com.example

import android.app.Application
import com.example.core.diagnostics.CrashReporter
import com.example.core.engine.CacheManager
import com.example.core.engine.ReferenceCorpusManager
import com.example.core.engine.ResourceManager
import com.example.core.engine.SourceReconstructionEngine
import com.example.core.engine.WorkspacePaths
import com.example.core.integration.ShizukuAccessManager
import com.example.core.security.SecurityManager
import com.example.core.security.SignatureVerifier
import com.example.data.ByteLabDatabase
import com.example.data.ByteLabRepository

/**
 * Application subclass wiring ByteLab's adaptive memory manager, security posture checks,
 * and optional Shizuku integration layer.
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
    lateinit var securityManager: SecurityManager
        private set
    lateinit var shizukuManager: ShizukuAccessManager
        private set

    override fun onCreate() {
        super.onCreate()
        CrashReporter.install(this)
        cacheManager = CacheManager(spillDir = WorkspacePaths.spillCacheDir(cacheDir))
        resourceManager = ResourceManager(context = this, cacheManager = cacheManager)
        corpusManager = ReferenceCorpusManager(context = this)
        engine = SourceReconstructionEngine(
            context = this,
            cacheManager = cacheManager,
            resourceManager = resourceManager,
            corpusManager = corpusManager
        )
        val db = ByteLabDatabase.getInstance(this)
        repository = ByteLabRepository(db.byteLabDao())
        val releasePins = SignatureVerifier.parseCertDigestPins(BuildConfig.RELEASE_CERT_SHA256)
        securityManager = SecurityManager(context = this, expectedReleaseCertSha256 = releasePins)
        securityManager.refresh(force = true)
        shizukuManager = ShizukuAccessManager(context = this)
        shizukuManager.register()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::resourceManager.isInitialized) {
            resourceManager.onTrimMemory(level)
        }
        if (::corpusManager.isInitialized && level >= TRIM_MEMORY_BACKGROUND) {
            corpusManager.releaseCache()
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
    }
}
