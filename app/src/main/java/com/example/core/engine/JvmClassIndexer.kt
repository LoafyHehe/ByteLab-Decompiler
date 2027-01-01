package com.example.core.engine

import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

/**
 * Lightweight JVM `.class` header/constant-pool indexer and nested JAR/APK helper.
 * Supports `.class`, `.jar`, `.war`, `.ear`, `.aar` (`classes.jar`), and multi-APK bundles (`.xapk`, `.apks`, `.apkm`).
 */
object JvmClassIndexer {

    data class JvmClassInfo(
        val internalName: String,
        val binaryName: String,
        val packageName: String,
        val simpleName: String,
        val majorVersion: Int,
        val minorVersion: Int,
        val javaVersionLabel: String,
        val accessFlags: Int,
        val superName: String?,
        val interfaceNames: List<String>,
        val fieldCount: Int,
        val methodCount: Int,
        val rawPath: String,
        val estimatedSize: Long,
        val isFrameworkCode: Boolean
    )

    data class NestedApkExtraction(
        val nestedApkFiles: List<File>,
        val nestedArchivePaths: List<String>
    )

    fun isClassFile(bytes: ByteArray): Boolean =
        bytes.size >= 10 &&
            bytes[0] == 0xCA.toByte() &&
            bytes[1] == 0xFE.toByte() &&
            bytes[2] == 0xBA.toByte() &&
            bytes[3] == 0xBE.toByte()

    fun javaVersionForMajor(major: Int): String = when (major) {
        45 -> "Java 1.1"
        46 -> "Java 1.2"
        47 -> "Java 1.3"
        48 -> "Java 1.4"
        49 -> "Java 5"
        50 -> "Java 6"
        51 -> "Java 7"
        52 -> "Java 8"
        53 -> "Java 9"
        54 -> "Java 10"
        55 -> "Java 11"
        56 -> "Java 12"
        57 -> "Java 13"
        58 -> "Java 14"
        59 -> "Java 15"
        60 -> "Java 16"
        61 -> "Java 17"
        62 -> "Java 18"
        63 -> "Java 19"
        64 -> "Java 20"
        65 -> "Java 21"
        66 -> "Java 22"
        67 -> "Java 23"
        else -> "Classfile v$major"
    }

    /**
     * Parses only the constant pool, this_class, super_class, interfaces, and field/method counts
     * from a `.class` byte slice without retaining bytecode arrays in memory.
     */
    fun parseClassMetadata(bytes: ByteArray, rawPath: String, estimatedSize: Long = bytes.size.toLong()): JvmClassInfo? {
        if (!isClassFile(bytes)) return null
        return runCatching {
            val dis = DataInputStream(ByteArrayInputStream(bytes))
            val magic = dis.readInt()
            if (magic != -0x35014542) return null
            val minor = dis.readUnsignedShort()
            val major = dis.readUnsignedShort()
            val cpCount = dis.readUnsignedShort()
            if (cpCount <= 1 || cpCount > 65535) return null

            val utf8s = HashMap<Int, String>()
            val classNameIndices = HashMap<Int, Int>()
            var idx = 1
            while (idx < cpCount) {
                val tag = dis.readUnsignedByte()
                when (tag) {
                    1 -> utf8s[idx] = dis.readUTF()
                    3, 4 -> dis.skipBytes(4)
                    5, 6 -> {
                        dis.skipBytes(8)
                        idx++ // Long and Double occupy 2 CP slots
                    }
                    7 -> classNameIndices[idx] = dis.readUnsignedShort()
                    8, 16, 19, 20 -> dis.skipBytes(2)
                    9, 10, 11, 12, 17, 18 -> dis.skipBytes(4)
                    15 -> dis.skipBytes(3)
                    else -> return null
                }
                idx++
            }

            val accessFlags = dis.readUnsignedShort()
            val thisClassIdx = dis.readUnsignedShort()
            val superClassIdx = dis.readUnsignedShort()
            val ifaceCount = dis.readUnsignedShort()
            val ifaces = ArrayList<String>(ifaceCount)
            repeat(ifaceCount) {
                val iIdx = dis.readUnsignedShort()
                classNameIndices[iIdx]?.let { u -> utf8s[u] }?.let { ifaces.add(it.replace('/', '.')) }
            }

            val fieldCount = dis.readUnsignedShort()
            repeat(fieldCount) {
                dis.skipBytes(6) // access_flags, name_index, descriptor_index
                val attrCount = dis.readUnsignedShort()
                repeat(attrCount) {
                    dis.skipBytes(2) // attribute_name_index
                    val len = dis.readInt().coerceAtLeast(0)
                    skipExact(dis, len)
                }
            }
            val methodCount = dis.readUnsignedShort()

            val internalName = classNameIndices[thisClassIdx]?.let { utf8s[it] }
                ?: rawPath.substringAfterLast("!/").removePrefix("WEB-INF/classes/").removeSuffix(".class")
            val binaryName = internalName.replace('/', '.')
            val pkg = binaryName.substringBeforeLast('.', "")
            val simple = binaryName.substringAfterLast('.').ifBlank { internalName }
            val superInternal = classNameIndices[superClassIdx]?.let { utf8s[it] }
            val isFw = isFrameworkPackage(pkg)

            JvmClassInfo(
                internalName = internalName,
                binaryName = binaryName,
                packageName = pkg,
                simpleName = simple,
                majorVersion = major,
                minorVersion = minor,
                javaVersionLabel = javaVersionForMajor(major),
                accessFlags = accessFlags,
                superName = superInternal?.replace('/', '.'),
                interfaceNames = ifaces,
                fieldCount = fieldCount,
                methodCount = methodCount,
                rawPath = rawPath,
                estimatedSize = estimatedSize,
                isFrameworkCode = isFw
            )
        }.getOrNull()
    }

    /**
     * Indexes `.class` files from `.jar`, `.war`, `.ear`, or `.aar` (`classes.jar`).
     * Uses streaming ZipInputStream for nested JARs with strict class caps.
     */
    fun indexJvmArchive(
        archiveFile: File,
        entries: List<ArchiveEntryMeta>,
        archiveReader: StreamingArchiveReader,
        maxClasses: Int = 2500
    ): List<JvmClassInfo> {
        val result = ArrayList<JvmClassInfo>(256)

        // 1. Direct `.class` entries in the outer archive (.jar, .war WEB-INF/classes/, etc.)
        val directClassEntries = entries.filter {
            !it.isDirectory &&
                it.path.endsWith(".class", ignoreCase = true) &&
                !it.path.endsWith("module-info.class", ignoreCase = true) &&
                !it.path.endsWith("package-info.class", ignoreCase = true)
        }.sortedBy { it.path.contains("$") } // prioritize outer classes first

        ZipFile(archiveFile).use { zip ->
            for (entryMeta in directClassEntries) {
                if (result.size >= maxClasses) break
                val ze = zip.getEntry(entryMeta.path) ?: continue
                runCatching {
                    val bytes = zip.getInputStream(ze).use { inp -> readBoundedBytes(inp, 512 * 1024) }
                    parseClassMetadata(bytes, entryMeta.path, entryMeta.uncompressedSize.coerceAtLeast(bytes.size.toLong()))
                        ?.let { result.add(it) }
                }
            }

            // 2. Nested `.jar` entries inside .aar (classes.jar), .war (WEB-INF/lib/*.jar), or .ear (*.jar)
            if (result.size < maxClasses) {
                val nestedJars = entries.filter {
                    !it.isDirectory && it.path.endsWith(".jar", ignoreCase = true)
                }.sortedByDescending { it.path == "classes.jar" }
                    .take(12)

                for (jarMeta in nestedJars) {
                    if (result.size >= maxClasses) break
                    val ze = zip.getEntry(jarMeta.path) ?: continue
                    if (jarMeta.uncompressedSize > 64L * 1024L * 1024L) continue
                    runCatching {
                        zip.getInputStream(ze).use { raw ->
                            ZipInputStream(raw.buffered(8192)).use { zis ->
                                var sub: ZipEntry? = zis.nextEntry
                                while (sub != null && result.size < maxClasses) {
                                    val subPath = archiveReader.sanitizeZipPath(sub.name)
                                    if (subPath != null && !sub.isDirectory &&
                                        subPath.endsWith(".class", ignoreCase = true) &&
                                        !subPath.endsWith("module-info.class", ignoreCase = true)
                                    ) {
                                        val bytes = readBoundedBytes(zis, 512 * 1024)
                                        parseClassMetadata(
                                            bytes = bytes,
                                            rawPath = "${jarMeta.path}!/$subPath",
                                            estimatedSize = sub.size.coerceAtLeast(bytes.size.toLong())
                                        )?.let { result.add(it) }
                                    }
                                    sub = zis.nextEntry
                                }
                            }
                        }
                    }
                }
            }
        }
        return result
    }

    /**
     * Reads `.class` bytes either from a standalone `.class` file, a ZIP entry (`com/Foo.class`),
     * or a nested JAR entry (`classes.jar!/com/Foo.class`).
     */
    fun readClassBytes(workspaceFile: File, rawPath: String, archiveReader: StreamingArchiveReader): ByteArray? {
        if (!archiveReader.isZipArchive(workspaceFile)) {
            if (!workspaceFile.exists() || workspaceFile.length() > 4L * 1024L * 1024L) return null
            return workspaceFile.readBytes()
        }
        val nestedIdx = rawPath.indexOf("!/")
        return if (nestedIdx < 0) {
            archiveReader.readEntryBounded(workspaceFile, rawPath, 2 * 1024 * 1024).bytes.takeIf { it.isNotEmpty() }
        } else {
            val jarEntryPath = rawPath.substring(0, nestedIdx)
            val innerPath = rawPath.substring(nestedIdx + 2)
            ZipFile(workspaceFile).use { zip ->
                val jarEntry = zip.getEntry(jarEntryPath) ?: return null
                zip.getInputStream(jarEntry).use { raw ->
                    ZipInputStream(raw.buffered(8192)).use { zis ->
                        var sub = zis.nextEntry
                        while (sub != null) {
                            if (sub.name.replace('\\', '/').trimStart('/') == innerPath) {
                                return readBoundedBytes(zis, 2 * 1024 * 1024)
                            }
                            sub = zis.nextEntry
                        }
                    }
                }
            }
            null
        }
    }

    /**
     * Extracts nested `.apk` entries inside `.xapk`, `.apkm`, or `.apks` split APK bundles into [cacheDir].
     */
    fun extractNestedApksIfNeeded(
        bundleFile: File,
        entries: List<ArchiveEntryMeta>,
        cacheDir: File,
        archiveReader: StreamingArchiveReader,
        isCancelled: () -> Boolean
    ): NestedApkExtraction {
        val apkEntries = entries.filter { !it.isDirectory && it.path.endsWith(".apk", ignoreCase = true) }
            .sortedByDescending { it.path.equals("base.apk", ignoreCase = true) || it.path.contains("base", ignoreCase = true) }
            .take(24)
        if (apkEntries.isEmpty()) return NestedApkExtraction(emptyList(), emptyList())

        val extracted = ArrayList<File>(apkEntries.size)
        val paths = ArrayList<String>(apkEntries.size)
        val nestedDir = File(cacheDir, "nested_apks").apply { mkdirs() }
        for (meta in apkEntries) {
            if (isCancelled()) break
            val target = File(nestedDir, meta.path.replace('/', '_'))
            runCatching {
                if (!target.exists() || target.length() == 0L) {
                    archiveReader.extractEntryToFileBounded(
                        archiveFile = bundleFile,
                        entryPath = meta.path,
                        destinationFile = target,
                        isCancelled = isCancelled
                    )
                }
                extracted.add(target)
                paths.add(meta.path)
            }
        }
        return NestedApkExtraction(extracted, paths)
    }

    private fun isFrameworkPackage(pkg: String): Boolean {
        return pkg.startsWith("android.") ||
            pkg.startsWith("androidx.") ||
            pkg.startsWith("com.google.") ||
            pkg.startsWith("kotlin.") ||
            pkg.startsWith("kotlinx.") ||
            pkg.startsWith("org.apache.") ||
            pkg.startsWith("org.slf4j") ||
            pkg.startsWith("com.squareup.") ||
            pkg.startsWith("okhttp3") ||
            pkg.startsWith("io.netty") ||
            pkg.startsWith("com.fasterxml.")
    }

    private fun readBoundedBytes(input: java.io.InputStream, maxBytes: Int): ByteArray {
        val buf = ByteArray(8192)
        val out = java.io.ByteArrayOutputStream()
        var total = 0
        while (total < maxBytes) {
            val read = input.read(buf, 0, minOf(buf.size, maxBytes - total))
            if (read <= 0) break
            out.write(buf, 0, read)
            total += read
        }
        return out.toByteArray()
    }

    private fun skipExact(dis: DataInputStream, len: Int) {
        var rem = len
        while (rem > 0) {
            val skipped = dis.skipBytes(rem)
            if (skipped <= 0) throw EOFException("Unexpected EOF skipping $rem bytes")
            rem -= skipped
        }
    }
}
