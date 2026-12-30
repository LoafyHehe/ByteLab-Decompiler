package com.example.core.engine

import com.android.tools.smali.dexlib2.DexFileFactory
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction10x
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction11n
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction11x
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21c
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.MethodImplementation
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableDexFile
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import com.android.tools.smali.dexlib2.writer.io.FileDataStore
import com.android.tools.smali.dexlib2.writer.pool.DexPool
import java.io.File
import java.util.zip.ZipFile

/**
 * Pure-JVM DEX & Inline Smali Bytecode Patcher (#9) powered by `com.android.tools.smali.dexlib2`.
 * Supports surgical constant-string replacement, boolean/void return forcing, call NOPing,
 * and automatic APK repack + RSA-2048 debug signing via [ApkRepackSigner].
 */
object SmaliDexPatcher {

    enum class PatchAction(val label: String) {
        REPLACE_STRING("Replace const-string"),
        FORCE_RETURN_TRUE("Force return true (1)"),
        FORCE_RETURN_FALSE("Force return false (0)"),
        FORCE_RETURN_VOID("Force return-void"),
        NOP_INVOKE("NOP invoke-* matching")
    }

    data class SmaliPatchSpec(
        val classDescriptor: String,
        val methodName: String = "",
        val action: PatchAction,
        val matchText: String = "",
        val replacementText: String = ""
    )

    data class DexPatchResult(
        val ok: Boolean,
        val dexEntryName: String,
        val patchedInstructions: Int,
        val patchedMethods: Int,
        val patchedDexFile: File? = null,
        val summary: String
    )

    /**
     * Parses a simplified inline Smali diff/directive or explicit [SmaliPatchSpec] and patches [dexFile] into [outDexFile].
     */
    fun patchDexFile(
        dexFile: File,
        outDexFile: File,
        spec: SmaliPatchSpec,
        dexEntryName: String = "classes.dex"
    ): DexPatchResult {
        if (!dexFile.exists()) {
            return DexPatchResult(false, dexEntryName, 0, 0, null, "DEX file not found: ${dexFile.name}")
        }
        return runCatching {
            val loaded = DexFileFactory.loadDexFile(dexFile, Opcodes.getDefault())
            val normDesc = normalizeDescriptor(spec.classDescriptor)
            var patchedInstCount = 0
            var patchedMethodCount = 0

            val newClasses = ArrayList<ClassDef>(loaded.classes.size)
            for (cls in loaded.classes) {
                val isTargetClass = normDesc.isBlank() ||
                    cls.type.equals(normDesc, ignoreCase = true) ||
                    cls.type.endsWith("/$normDesc", ignoreCase = true)
                if (!isTargetClass) {
                    newClasses.add(cls)
                    continue
                }

                val updatedMethods = ArrayList<Method>()
                var classChanged = false
                for (method in cls.methods) {
                    val isTargetMethod = spec.methodName.isBlank() ||
                        method.name.equals(spec.methodName.trim(), ignoreCase = false)
                    val impl = method.implementation
                    if (!isTargetMethod || impl == null) {
                        updatedMethods.add(method)
                        continue
                    }

                    val (newImpl, hits) = rewriteMethodImplementation(impl, spec)
                    if (hits > 0) {
                        classChanged = true
                        patchedInstCount += hits
                        patchedMethodCount++
                        updatedMethods.add(
                            ImmutableMethod(
                                method.definingClass,
                                method.name,
                                method.parameters,
                                method.returnType,
                                method.accessFlags,
                                method.annotations,
                                method.hiddenApiRestrictions,
                                newImpl
                            )
                        )
                    } else {
                        updatedMethods.add(method)
                    }
                }

                if (classChanged) {
                    newClasses.add(
                        ImmutableClassDef(
                            cls.type,
                            cls.accessFlags,
                            cls.superclass,
                            cls.interfaces,
                            cls.sourceFile,
                            cls.annotations,
                            cls.fields,
                            updatedMethods
                        )
                    )
                } else {
                    newClasses.add(cls)
                }
            }

            if (patchedMethodCount == 0) {
                return DexPatchResult(
                    ok = false,
                    dexEntryName = dexEntryName,
                    patchedInstructions = 0,
                    patchedMethods = 0,
                    patchedDexFile = null,
                    summary = "No matching class/method/instruction found for ${spec.classDescriptor} ${spec.methodName}"
                )
            }

            outDexFile.parentFile?.mkdirs()
            val outDex = ImmutableDexFile(loaded.opcodes, newClasses)
            DexPool.writeTo(FileDataStore(outDexFile), outDex)
            DexPatchResult(
                ok = true,
                dexEntryName = dexEntryName,
                patchedInstructions = patchedInstCount,
                patchedMethods = patchedMethodCount,
                patchedDexFile = outDexFile,
                summary = "Patched $patchedInstCount instruction(s) across $patchedMethodCount method(s) in $dexEntryName"
            )
        }.getOrElse { err ->
            DexPatchResult(false, dexEntryName, 0, 0, null, "DEX patch failed: ${err.message}")
        }
    }

    /**
     * Extracts [dexEntryName] (or searches `classes*.dex` for [spec.classDescriptor]), applies [spec],
     * and repacks + debug-signs the archive into [outputApk].
     */
    fun patchApkAndDebugSign(
        sourceArchive: File,
        outputApk: File,
        workDir: File,
        spec: SmaliPatchSpec,
        preferredDexEntry: String = "classes.dex"
    ): Result<Pair<DexPatchResult, ApkRepackSigner.RepackResult>> = runCatching {
        require(sourceArchive.exists()) { "Source APK/ZIP does not exist." }
        workDir.mkdirs()

        val dexEntries = ZipFile(sourceArchive).use { zf ->
            zf.entries().asSequence()
                .filter { !it.isDirectory && it.name.endsWith(".dex", ignoreCase = true) }
                .map { it.name }
                .sortedWith(compareBy<String>({ it != preferredDexEntry }, { it }))
                .toList()
        }
        require(dexEntries.isNotEmpty()) { "Archive contains no classes*.dex files to patch." }

        var chosenResult: DexPatchResult? = null
        var chosenDexEntry = preferredDexEntry
        val outDexFile = File(workDir, "patched_${System.currentTimeMillis()}.dex")

        for (entryName in dexEntries) {
            val rawDex = File(workDir, entryName.replace('/', '_'))
            ZipFile(sourceArchive).use { zf ->
                val ze = zf.getEntry(entryName) ?: return@use
                zf.getInputStream(ze).use { inp ->
                    rawDex.outputStream().use { out -> inp.copyTo(out) }
                }
            }
            if (!rawDex.exists()) continue
            val res = patchDexFile(rawDex, outDexFile, spec, entryName)
            runCatching { rawDex.delete() }
            if (res.ok && res.patchedDexFile != null) {
                chosenResult = res
                chosenDexEntry = entryName
                break
            }
        }

        val finalPatch = chosenResult ?: error("No matching DEX class/instruction found across ${dexEntries.size} DEX file(s).")
        val patchedBytes = finalPatch.patchedDexFile!!.readBytes()
        runCatching { finalPatch.patchedDexFile.delete() }

        val repack = ApkRepackSigner.repackAndDebugSign(
            sourceArchive = sourceArchive,
            outputApk = outputApk,
            overrides = mapOf(chosenDexEntry to patchedBytes)
        )
        finalPatch to repack
    }

    private fun rewriteMethodImplementation(
        impl: MethodImplementation,
        spec: SmaliPatchSpec
    ): Pair<MethodImplementation, Int> {
        val mutable = MutableMethodImplementation(impl)
        when (spec.action) {
            PatchAction.FORCE_RETURN_TRUE, PatchAction.FORCE_RETURN_FALSE -> {
                val count = mutable.instructions.size
                for (i in count - 1 downTo 0) mutable.removeInstruction(i)
                val lit = if (spec.action == PatchAction.FORCE_RETURN_TRUE) 1 else 0
                mutable.addInstruction(BuilderInstruction11n(Opcode.CONST_4, 0, lit))
                mutable.addInstruction(BuilderInstruction11x(Opcode.RETURN, 0))
                return mutable to 2
            }
            PatchAction.FORCE_RETURN_VOID -> {
                val count = mutable.instructions.size
                for (i in count - 1 downTo 0) mutable.removeInstruction(i)
                mutable.addInstruction(BuilderInstruction10x(Opcode.RETURN_VOID))
                return mutable to 1
            }
            PatchAction.REPLACE_STRING -> {
                var hits = 0
                val instrs = mutable.instructions.toList()
                for (idx in instrs.indices) {
                    val insn = instrs[idx]
                    if ((insn.opcode == Opcode.CONST_STRING || insn.opcode == Opcode.CONST_STRING_JUMBO) &&
                        insn is ReferenceInstruction &&
                        insn is OneRegisterInstruction
                    ) {
                        val strRef = insn.reference as? StringReference ?: continue
                        val current = strRef.string
                        val matches = spec.matchText.isBlank() || current.contains(spec.matchText)
                        if (matches) {
                            val updated = if (spec.matchText.isBlank()) {
                                spec.replacementText
                            } else {
                                current.replace(spec.matchText, spec.replacementText)
                            }
                            mutable.replaceInstruction(
                                idx,
                                BuilderInstruction21c(
                                    Opcode.CONST_STRING,
                                    insn.registerA,
                                    ImmutableStringReference(updated)
                                )
                            )
                            hits++
                        }
                    }
                }
                return mutable to hits
            }
            PatchAction.NOP_INVOKE -> {
                var hits = 0
                val needle = spec.matchText.trim()
                if (needle.isEmpty()) return impl to 0
                val instrs = mutable.instructions.toList()
                for (idx in instrs.indices) {
                    val insn = instrs[idx]
                    if (insn.opcode.name.startsWith("INVOKE") && insn is ReferenceInstruction) {
                        val mRef = insn.reference as? MethodReference ?: continue
                        val sig = "${mRef.definingClass}->${mRef.name}"
                        if (sig.contains(needle, ignoreCase = true)) {
                            mutable.replaceInstruction(idx, BuilderInstruction10x(Opcode.NOP))
                            hits++
                        }
                    }
                }
                return mutable to hits
            }
        }
    }

    private fun normalizeDescriptor(raw: String): String {
        val t = raw.trim().removeSuffix(".smali").removeSuffix(".java").removeSuffix(".kt")
        if (t.isEmpty()) return ""
        if (t.startsWith("L") && t.endsWith(";")) return t
        return "L${t.replace('.', '/')};"
    }
}
