package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ByteLabDao {

    @Query("SELECT * FROM projects ORDER BY analyzedAtMs DESC")
    fun observeProjects(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects WHERE projectId = :projectId LIMIT 1")
    suspend fun getProject(projectId: String): ProjectEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProject(project: ProjectEntity)

    @Query("DELETE FROM projects WHERE projectId = :projectId")
    suspend fun deleteProject(projectId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNodes(nodes: List<ProjectNodeEntity>)

    @Query("DELETE FROM project_nodes WHERE projectId = :projectId")
    suspend fun deleteNodesForProject(projectId: String)

    @Query("SELECT * FROM project_nodes WHERE projectId = :projectId AND parentPath = :parentPath ORDER BY (kind = 'FOLDER') DESC, displayName ASC LIMIT :limit")
    suspend fun getChildren(projectId: String, parentPath: String, limit: Int = 600): List<ProjectNodeEntity>

    @Query("SELECT * FROM project_nodes WHERE projectId = :projectId AND provenance = :provenance AND kind != 'FOLDER' ORDER BY virtualPath ASC LIMIT :limit")
    suspend fun getNodesByProvenance(projectId: String, provenance: String, limit: Int = 500): List<ProjectNodeEntity>

    @Query("SELECT * FROM project_nodes WHERE projectId = :projectId AND kind IN (:kinds) ORDER BY virtualPath ASC LIMIT :limit")
    suspend fun getNodesByKinds(projectId: String, kinds: List<String>, limit: Int = 500): List<ProjectNodeEntity>

    @Query("SELECT * FROM project_nodes WHERE projectId = :projectId AND virtualPath = :virtualPath LIMIT 1")
    suspend fun getNode(projectId: String, virtualPath: String): ProjectNodeEntity?

    @Query("SELECT * FROM project_nodes WHERE projectId = :projectId ORDER BY virtualPath ASC LIMIT :limit")
    suspend fun getAllNodesBounded(projectId: String, limit: Int = 2500): List<ProjectNodeEntity>

    @Query(
        """
        SELECT * FROM project_nodes
        WHERE projectId = :projectId AND kind != 'FOLDER'
        ORDER BY
          CASE
            WHEN kind IN ('MANIFEST', 'GRADLE_META') THEN 0
            WHEN provenance = 'ORIGINAL_SOURCE' THEN 1
            WHEN isFrameworkGenerated = 0 AND kind IN ('RESOURCE_XML', 'PLIST', 'DOTNET_PROJECT', 'CPP_HEADER') THEN 2
            WHEN isFrameworkGenerated = 0 THEN 3
            ELSE 4
          END ASC,
          virtualPath ASC
        LIMIT :limit
        """
    )
    suspend fun getNodesForExport(projectId: String, limit: Int = 12000): List<ProjectNodeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDexClasses(classes: List<DexClassEntity>)

    @Query("DELETE FROM dex_classes WHERE projectId = :projectId")
    suspend fun deleteDexClassesForProject(projectId: String)

    @Query("SELECT * FROM dex_classes WHERE projectId = :projectId AND simpleName = :simpleName LIMIT 1")
    suspend fun findDexClassBySimpleName(projectId: String, simpleName: String): DexClassEntity?

    @Query("SELECT * FROM dex_classes WHERE projectId = :projectId AND binaryName = :binaryName LIMIT 1")
    suspend fun findDexClassByBinaryName(projectId: String, binaryName: String): DexClassEntity?

    @Query("SELECT * FROM dex_classes WHERE projectId = :projectId LIMIT :limit")
    suspend fun getDexClassesBounded(projectId: String, limit: Int = 2500): List<DexClassEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSymbols(symbols: List<SymbolEntity>)

    @Query("DELETE FROM symbols WHERE projectId = :projectId")
    suspend fun deleteSymbolsForProject(projectId: String)

    @Query(
        """
        SELECT symbols.* FROM symbols
        JOIN symbol_fts ON symbols.rowid = symbol_fts.rowid
        WHERE symbols.projectId = :projectId AND symbol_fts MATCH :ftsQuery
        LIMIT :limit
        """
    )
    suspend fun searchSymbolsFts(projectId: String, ftsQuery: String, limit: Int = 120): List<SymbolEntity>

    @Query(
        """
        SELECT symbols.* FROM symbols
        JOIN symbol_fts ON symbols.rowid = symbol_fts.rowid
        WHERE symbols.projectId = :projectId AND symbols.symbolKind = :kind AND symbol_fts MATCH :ftsQuery
        LIMIT :limit
        """
    )
    suspend fun searchSymbolsFtsByKind(projectId: String, kind: String, ftsQuery: String, limit: Int = 120): List<SymbolEntity>

    @Query("SELECT * FROM symbols WHERE projectId = :projectId ORDER BY name ASC LIMIT :limit")
    suspend fun getRecentSymbols(projectId: String, limit: Int = 60): List<SymbolEntity>

    @Query("SELECT * FROM symbols WHERE projectId = :projectId AND symbolKind = :kind ORDER BY name ASC LIMIT :limit")
    suspend fun getSymbolsByKind(projectId: String, kind: String, limit: Int = 80): List<SymbolEntity>

    @Query(
        """
        SELECT symbols.* FROM symbols
        JOIN symbol_fts ON symbols.rowid = symbol_fts.rowid
        WHERE symbols.projectId = :projectId
          AND symbols.qualifiedName LIKE :packagePrefix || '%'
          AND symbol_fts MATCH :ftsQuery
        LIMIT :limit
        """
    )
    suspend fun searchSymbolsFtsInPackage(
        projectId: String,
        packagePrefix: String,
        ftsQuery: String,
        limit: Int = 120
    ): List<SymbolEntity>

    @Query("SELECT COUNT(*) FROM symbols WHERE projectId = :projectId")
    suspend fun countSymbolsForProject(projectId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMalwareScan(scan: MalwareScanEntity)

    @Query("SELECT * FROM malware_scans ORDER BY scannedAtMs DESC LIMIT :limit")
    fun observeMalwareScans(limit: Int = 50): Flow<List<MalwareScanEntity>>

    @Query("SELECT * FROM malware_scans WHERE projectId = :projectId ORDER BY scannedAtMs DESC LIMIT 1")
    suspend fun getLatestScanForProject(projectId: String): MalwareScanEntity?

    @Query("DELETE FROM malware_scans WHERE scanId = :scanId")
    suspend fun deleteMalwareScan(scanId: String)

    @Query("DELETE FROM malware_scans")
    suspend fun clearMalwareScans()
}
