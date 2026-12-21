package com.example.core.engine.backends

import com.example.core.engine.BackendType
import com.example.core.engine.DexClassSummary
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReconstructionOutput
import java.io.File

interface ReconstructionBackend {
    val type: BackendType

    fun supports(node: ReconstructedNode): Boolean

    suspend fun reconstruct(
        workspaceArchive: File,
        tempDexDir: File,
        node: ReconstructedNode,
        classSummary: DexClassSummary?
    ): ReconstructionOutput
}
