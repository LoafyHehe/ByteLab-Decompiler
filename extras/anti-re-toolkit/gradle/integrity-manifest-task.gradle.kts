import java.security.MessageDigest
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction

/**
 * Optional Gradle snippet extracted from ByteLab (MIT License, Copyright (c) 2026 LoafyHehe).
 * Paste into your app/build.gradle.kts to generate a build-time asset hash manifest and
 * require a valid release signing certificate SHA-256 pin before assembling release builds.
 */
abstract class VerifyReleaseCertPinTask : DefaultTask() {
  @get:Input
  abstract val pinValue: Property<String>

  @TaskAction
  fun verify() {
    val tokens = pinValue.get()
      .split(',', ';', ' ', '\n', '\r', '\t')
      .map { it.replace(":", "").trim().lowercase() }
      .filter { it.isNotEmpty() }
    val valid = tokens.filter { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }
    if (valid.isEmpty()) {
      throw GradleException(
        "RELEASE_CERT_SHA256 is not configured with a valid 64-hex SHA-256 certificate digest."
      )
    }
  }
}

abstract class GenerateIntegrityManifestTask : DefaultTask() {
  @get:InputFile
  abstract val sentinelMarkerFile: RegularFileProperty

  @get:OutputFile
  abstract val outputManifest: RegularFileProperty

  private fun sha256Hex(file: java.io.File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
      val buf = ByteArray(8192)
      while (true) {
        val n = input.read(buf)
        if (n <= 0) break
        digest.update(buf, 0, n)
      }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
  }

  @TaskAction
  fun generate() {
    val sentinelHash = sha256Hex(sentinelMarkerFile.get().asFile)
    val outFile = outputManifest.get().asFile
    outFile.parentFile?.mkdirs()
    outFile.writeText(
      """
      {
        "schemaVersion": 1,
        "generatedBy": "gradle:generateIntegrityManifest",
        "assets": {
          "app_sentinel.marker": "$sentinelHash"
        }
      }
      """.trimIndent()
    )
  }
}
