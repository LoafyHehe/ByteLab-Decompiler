package com.example.core.engine

import java.util.UUID

/**
 * Generates compilable Visual Studio 2022 Solution (`.sln`) and SDK-style MSBuild
 * project files (`.csproj`, `.fsproj`, `.vbproj`) from inspected managed .NET assemblies.
 */
object DotNetProjectGenerator {

    data class GeneratedProjectFiles(
        val assemblyName: String,
        val projectExtension: String,
        val solutionFileName: String,
        val projectFileName: String,
        val projectRelativePath: String,
        val solutionContent: String,
        val projectContent: String
    )

    fun generate(
        inspection: DotNetPeParser.PeInspectionResult,
        dialect: DotNetDialectReconstructor.DotNetLanguage = DotNetDialectReconstructor.detectLanguage(inspection)
    ): GeneratedProjectFiles {
        val rawName = inspection.assemblyName
            .ifBlank { "ReconstructedApp" }
            .removeSuffix(".dll")
            .removeSuffix(".exe")
            .replace(Regex("""[^A-Za-z0-9._-]"""), "_")
        val assemblyName = rawName.ifBlank { "ReconstructedApp" }
        val projExt = when (dialect) {
            DotNetDialectReconstructor.DotNetLanguage.FSHARP -> "fsproj"
            DotNetDialectReconstructor.DotNetLanguage.VISUAL_BASIC -> "vbproj"
            DotNetDialectReconstructor.DotNetLanguage.CSHARP -> "csproj"
        }
        val solutionFileName = "$assemblyName.sln"
        val projectFileName = "$assemblyName.$projExt"
        val projectRelativePath = "src/$assemblyName/$projectFileName"
        val slnContent = generateSolutionFile(assemblyName, projectRelativePath, dialect)
        val projContent = generateProjectFile(inspection, dialect, assemblyName)
        return GeneratedProjectFiles(
            assemblyName = assemblyName,
            projectExtension = projExt,
            solutionFileName = solutionFileName,
            projectFileName = projectFileName,
            projectRelativePath = projectRelativePath,
            solutionContent = slnContent,
            projectContent = projContent
        )
    }

    fun generateSolutionFile(
        assemblyName: String,
        projectRelativePath: String = "src/$assemblyName/$assemblyName.csproj",
        dialect: DotNetDialectReconstructor.DotNetLanguage = DotNetDialectReconstructor.DotNetLanguage.CSHARP
    ): String {
        val typeGuid = when (dialect) {
            DotNetDialectReconstructor.DotNetLanguage.FSHARP -> FSHARP_PROJECT_TYPE_GUID
            DotNetDialectReconstructor.DotNetLanguage.VISUAL_BASIC -> VB_PROJECT_TYPE_GUID
            DotNetDialectReconstructor.DotNetLanguage.CSHARP -> CSHARP_PROJECT_TYPE_GUID
        }
        val projectGuid = deterministicGuid("proj:$assemblyName")
        val solutionGuid = deterministicGuid("sln:$assemblyName")
        val winPath = projectRelativePath.replace('/', '\\')
        return buildString {
            appendLine()
            appendLine("Microsoft Visual Studio Solution File, Format Version 12.00")
            appendLine("# Visual Studio Version 17")
            appendLine("VisualStudioVersion = 17.8.34330.188")
            appendLine("MinimumVisualStudioVersion = 10.0.40219.1")
            appendLine("Project(\"{$typeGuid}\") = \"$assemblyName\", \"$winPath\", \"{$projectGuid}\"")
            appendLine("EndProject")
            appendLine("Global")
            appendLine("\tGlobalSection(SolutionConfigurationPlatforms) = preSolution")
            appendLine("\t\tDebug|Any CPU = Debug|Any CPU")
            appendLine("\t\tRelease|Any CPU = Release|Any CPU")
            appendLine("\tEndGlobalSection")
            appendLine("\tGlobalSection(ProjectConfigurationPlatforms) = postSolution")
            appendLine("\t\t{$projectGuid}.Debug|Any CPU.ActiveCfg = Debug|Any CPU")
            appendLine("\t\t{$projectGuid}.Debug|Any CPU.Build.0 = Debug|Any CPU")
            appendLine("\t\t{$projectGuid}.Release|Any CPU.ActiveCfg = Release|Any CPU")
            appendLine("\t\t{$projectGuid}.Release|Any CPU.Build.0 = Release|Any CPU")
            appendLine("\tEndGlobalSection")
            appendLine("\tGlobalSection(SolutionProperties) = preSolution")
            appendLine("\t\tHideSolutionNode = FALSE")
            appendLine("\tEndGlobalSection")
            appendLine("\tGlobalSection(ExtensibilityGlobals) = postSolution")
            appendLine("\t\tSolutionGuid = {$solutionGuid}")
            appendLine("\tEndGlobalSection")
            appendLine("EndGlobal")
        }
    }

    fun generateProjectFile(
        inspection: DotNetPeParser.PeInspectionResult,
        dialect: DotNetDialectReconstructor.DotNetLanguage = DotNetDialectReconstructor.detectLanguage(inspection),
        safeAssemblyName: String = inspection.assemblyName.ifBlank { "ReconstructedApp" }
            .removeSuffix(".dll").removeSuffix(".exe")
            .replace(Regex("""[^A-Za-z0-9._-]"""), "_")
            .ifBlank { "ReconstructedApp" }
    ): String {
        val outputType = if (inspection.isDll) "Library" else "Exe"
        val targetFramework = inferTargetFramework(inspection.clrVersion, inspection.referencedAssemblies)
        val rootNamespace = inferRootNamespace(inspection, safeAssemblyName)
        val version = inspection.assemblyVersion.takeIf {
            it.isNotBlank() && it != "—" && it != "0.0.0.0"
        } ?: "1.0.0.0"
        val externalRefs = inspection.referencedAssemblies
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .filterNot { isInboxFrameworkAssembly(it) }
        val fsharpSources = if (dialect == DotNetDialectReconstructor.DotNetLanguage.FSHARP) {
            inspection.types
                .filterNot { it.isCompilerGenerated || it.name == "<Module>" }
                .take(250)
                .map { t ->
                    val nsPath = if (t.namespace.isBlank()) "Global" else t.namespace
                    val safeSimple = t.name.replace(Regex("""[<>`:/*?\\]"""), "_")
                    "$nsPath\\$safeSimple.fs"
                }
        } else emptyList()

        return buildString {
            appendLine("<Project Sdk=\"Microsoft.NET.Sdk\">")
            appendLine()
            appendLine("  <PropertyGroup>")
            appendLine("    <OutputType>$outputType</OutputType>")
            appendLine("    <TargetFramework>$targetFramework</TargetFramework>")
            appendLine("    <AssemblyName>${escapeXml(safeAssemblyName)}</AssemblyName>")
            appendLine("    <RootNamespace>${escapeXml(rootNamespace)}</RootNamespace>")
            appendLine("    <AssemblyVersion>${escapeXml(version)}</AssemblyVersion>")
            if (dialect != DotNetDialectReconstructor.DotNetLanguage.FSHARP) {
                appendLine("    <ImplicitUsings>enable</ImplicitUsings>")
                appendLine("    <Nullable>enable</Nullable>")
            }
            if (dialect == DotNetDialectReconstructor.DotNetLanguage.CSHARP) {
                appendLine("    <LangVersion>latest</LangVersion>")
            }
            appendLine("    <GenerateAssemblyInfo>false</GenerateAssemblyInfo>")
            appendLine("  </PropertyGroup>")
            if (externalRefs.isNotEmpty()) {
                appendLine()
                appendLine("  <!-- External assembly references recovered from AssemblyRef table -->")
                appendLine("  <ItemGroup>")
                for (ref in externalRefs.take(80)) {
                    appendLine("    <PackageReference Include=\"${escapeXml(ref)}\" Version=\"*\" />")
                }
                appendLine("  </ItemGroup>")
            }
            if (fsharpSources.isNotEmpty()) {
                appendLine()
                appendLine("  <!-- F# requires explicit compile order -->")
                appendLine("  <ItemGroup>")
                for (src in fsharpSources) {
                    appendLine("    <Compile Include=\"${escapeXml(src)}\" />")
                }
                appendLine("  </ItemGroup>")
            }
            appendLine()
            appendLine("</Project>")
        }
    }

    private fun inferTargetFramework(clrVersion: String, refs: List<String>): String {
        val v = clrVersion.lowercase()
        val hasNetStandard = refs.any { it.equals("netstandard", ignoreCase = true) }
        val hasNetCore = refs.any { it.equals("System.Runtime", ignoreCase = true) }
        return when {
            hasNetStandard -> "netstandard2.1"
            v.contains("v2.0") -> "net48"
            v.contains("v4.0") && !hasNetCore -> "net48"
            else -> "net8.0"
        }
    }

    private fun inferRootNamespace(inspection: DotNetPeParser.PeInspectionResult, fallback: String): String {
        val firstNs = inspection.types
            .map { it.namespace.trim() }
            .firstOrNull { it.isNotBlank() && !it.startsWith("<") && !it.startsWith("System") }
        return firstNs?.substringBefore('.') ?: fallback
    }

    private fun isInboxFrameworkAssembly(name: String): Boolean {
        val lower = name.lowercase()
        return lower == "mscorlib" ||
            lower == "netstandard" ||
            lower == "system" ||
            lower == "system.core" ||
            lower == "system.runtime" ||
            lower == "system.console" ||
            lower == "system.collections" ||
            lower == "system.linq" ||
            lower == "system.io" ||
            lower == "system.text.encoding" ||
            lower == "system.threading" ||
            lower == "system.threading.tasks" ||
            lower == "system.private.corelib" ||
            lower == "microsoft.visualbasic" ||
            lower == "microsoft.visualbasic.core"
    }

    private fun deterministicGuid(seed: String): String =
        UUID.nameUUIDFromBytes(seed.toByteArray(Charsets.UTF_8)).toString().uppercase()

    private fun escapeXml(raw: String): String = raw
        .replace("&", "&amp;")
        .replace("\"", "&quot;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")

    private const val CSHARP_PROJECT_TYPE_GUID = "FAE04EC0-301F-11D3-BF4B-00C04F79EFBC"
    private const val FSHARP_PROJECT_TYPE_GUID = "F2A71F9B-5D33-465A-A702-920D77279786"
    private const val VB_PROJECT_TYPE_GUID = "F184B08F-C81C-45F6-A57F-5ABD9991F28F"
}
