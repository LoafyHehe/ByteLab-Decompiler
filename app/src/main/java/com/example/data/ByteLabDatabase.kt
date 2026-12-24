package com.example.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Room
import androidx.room.RoomDatabase

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val projectId: String,
    val displayName: String,
    val packageName: String,
    val versionName: String,
    val workspacePath: String,
    val sha256: String,
    val fileSizeBytes: Long,
    val primaryLanguage: String,
    val primaryFramework: String,
    val detectedFrameworksCsv: String,
    val dexCount: Int,
    val classCount: Int,
    val kotlinClassCount: Int,
    val composeClassCount: Int,
    val entryCount: Int,
    val assetCount: Int,
    val nativeLibCount: Int,
    val originalCount: Int,
    val decompiledCount: Int,
    val metadataCount: Int,
    val generatedCount: Int,
    val overallConfidence: Float,
    val metadataJson: String,
    val analyzedAtMs: Long
)

@Entity(
    tableName = "project_nodes",
    primaryKeys = ["projectId", "virtualPath"],
    indices = [
        Index(value = ["projectId", "parentPath"]),
        Index(value = ["projectId", "provenance"])
    ]
)
data class ProjectNodeEntity(
    val projectId: String,
    val virtualPath: String,
    val rawArchivePath: String?,
    val displayName: String,
    val parentPath: String,
    val kind: String,
    val provenance: String,
    val recommendedBackend: String,
    val sizeBytes: Long,
    val confidence: Float,
    val isFrameworkGenerated: Boolean,
    val summary: String
)

@Entity(
    tableName = "symbols",
    indices = [Index(value = ["projectId", "symbolKind"])]
)
data class SymbolEntity(
    @PrimaryKey(autoGenerate = true) val rowid: Long = 0L,
    val projectId: String,
    val name: String,
    val qualifiedName: String,
    val symbolKind: String, // CLASS, PACKAGE, METHOD, FIELD, NATIVE_SYM, RESOURCE, ASSET, NATIVE_LIB, MANIFEST
    val virtualPath: String,
    val dexEntryName: String,
    val provenance: String,
    val tags: String
)

@Fts4(contentEntity = SymbolEntity::class)
@Entity(tableName = "symbol_fts")
data class SymbolFtsEntity(
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "qualifiedName") val qualifiedName: String,
    @ColumnInfo(name = "symbolKind") val symbolKind: String,
    @ColumnInfo(name = "tags") val tags: String
)

@Entity(
    tableName = "dex_classes",
    primaryKeys = ["projectId", "descriptor"],
    indices = [Index(value = ["projectId", "packageName"])]
)
data class DexClassEntity(
    val projectId: String,
    val descriptor: String,
    val binaryName: String,
    val packageName: String,
    val simpleName: String,
    val dexEntryName: String,
    val accessFlags: Int,
    val superDescriptor: String?,
    val interfaceCount: Int,
    val fieldCount: Int,
    val methodCount: Int,
    val hasKotlinMetadata: Boolean,
    val isComposeGenerated: Boolean,
    val isFrameworkCode: Boolean
)

@Entity(
    tableName = "malware_scans",
    indices = [Index(value = ["projectId", "scannedAtMs"])]
)
data class MalwareScanEntity(
    @PrimaryKey val scanId: String,
    val projectId: String,
    val targetName: String,
    val targetSha256: String,
    val scannedAtMs: Long,
    val overallRiskLevel: String,
    val overallScore: Int,
    val confirmedCount: Int,
    val suspiciousCount: Int,
    val benignCount: Int,
    val reportJson: String
)

@Database(
    entities = [
        ProjectEntity::class,
        ProjectNodeEntity::class,
        SymbolEntity::class,
        SymbolFtsEntity::class,
        DexClassEntity::class,
        MalwareScanEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class ByteLabDatabase : RoomDatabase() {
    abstract fun byteLabDao(): ByteLabDao

    companion object {
        @Volatile
        private var INSTANCE: ByteLabDatabase? = null

        fun getInstance(context: Context): ByteLabDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ByteLabDatabase::class.java,
                    "bytelab_index.db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
