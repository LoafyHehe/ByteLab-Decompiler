package com.example

import android.app.Application
import com.example.core.engine.CacheManager
import com.example.core.engine.ReferenceCorpusManager
import com.example.core.engine.ResourceManager
import com.example.core.engine.SourceReconstructionEngine
import com.example.core.engine.WorkspacePaths
import com.example.data.ByteLabDatabase
import com.example.data.ByteLabRepository

/**
 * Application subclass wiring ByteLab's adaptive memory manager to Android's
 * onTrimMemory and onLowMemory callbacks.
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

    override fun onCreate() {
        super.onCreate()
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
