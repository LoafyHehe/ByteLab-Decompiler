import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy
import java.security.MessageDigest
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction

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
        "BYTELAB_RELEASE_CERT_SHA256 is not configured with a valid 64-hex SHA-256 certificate digest. " +
          "Set -PBYTELAB_RELEASE_CERT_SHA256=... or env var BYTELAB_RELEASE_CERT_SHA256 before building a release artifact."
      )
    }
  }
}

abstract class GenerateIntegrityManifestTask : DefaultTask() {
  @get:InputFile
  abstract val corpusIndexFile: RegularFileProperty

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
    val corpusHash = sha256Hex(corpusIndexFile.get().asFile)
    val sentinelHash = sha256Hex(sentinelMarkerFile.get().asFile)
    val outFile = outputManifest.get().asFile
    outFile.parentFile?.mkdirs()
    outFile.writeText(
      buildString {
        appendLine("{")
        appendLine("  \"schemaVersion\": 1,")
        appendLine("  \"generatedBy\": \"gradle:generateIntegrityManifest\",")
        appendLine("  \"assets\": {")
        appendLine("    \"bytelab_sentinel.marker\": \"$sentinelHash\",")
        appendLine("    \"reference-corpus/corpus-index.json\": \"$corpusHash\"")
        appendLine("  },")
        appendLine("  \"optionalNativeLibs\": [")
        appendLine("    \"libbytelab_core.so\"")
        appendLine("  ]")
        appendLine("}")
      }
    )
  }
}

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
  alias(libs.plugins.google.services)
  alias(libs.plugins.kotlin.serialization)
}

val releaseCertSha256Raw: String = providers.gradleProperty("BYTELAB_RELEASE_CERT_SHA256")
  .orElse(providers.environmentVariable("BYTELAB_RELEASE_CERT_SHA256"))
  .orElse("")
  .get()
  .trim()

val escapedReleaseCertSha256: String = releaseCertSha256Raw
  .replace("\\", "\\\\")
  .replace("\"", "\\\"")

android {
  namespace = "com.example"
  compileSdk { version = release(37) { minorApiLevel = 0 } }

  defaultConfig {
    applicationId = "com.aistudio.bytelab.kqrmzx"
    minSdk = 24
    targetSdk = 37
    versionCode = 1
    versionName = "1.0"

    buildConfigField("String", "RELEASE_CERT_SHA256", "\"$escapedReleaseCertSha256\"")
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }
  compileOptions {
    isCoreLibraryDesugaringEnabled = true
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  packaging {
    jniLibs {
      keepDebugSymbols += setOf("**/libbytelab_core.so")
    }
    resources {
      excludes += setOf(
        "META-INF/DEPENDENCIES",
        "META-INF/LICENSE",
        "META-INF/LICENSE.txt",
        "META-INF/license.txt",
        "META-INF/NOTICE",
        "META-INF/NOTICE.txt",
        "META-INF/notice.txt",
        "META-INF/AL2.0",
        "META-INF/LGPL2.1",
        "META-INF/*.kotlin_module"
      )
    }
  }
  buildFeatures {
    compose = true
    buildConfig = true
    aidl = true
  }
  testOptions {
    unitTests {
      isIncludeAndroidResources = true
      all {
        val nativeLibDir = project.findProperty("bytelab.nativeLibDir")?.toString()
        if (!nativeLibDir.isNullOrBlank()) {
          it.systemProperty("java.library.path", nativeLibDir)
          // JVM forbids loading the same native library into multiple ClassLoaders per process;
          // isolate each test class so Robolectric's SandboxClassLoader and JVM tests don't collide.
          it.forkEvery = 1L
        }
        val reqNative = project.findProperty("bytelab.requireNativeJni")?.toString()
        if (!reqNative.isNullOrBlank()) {
          it.systemProperty("bytelab.requireNativeJni", reqNative)
        }
      }
    }
  }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
}

googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN }

val verifyReleaseCertPin = tasks.register<VerifyReleaseCertPinTask>("verifyReleaseCertPin") {
  pinValue.set(releaseCertSha256Raw)
}

val generateIntegrityManifest = tasks.register<GenerateIntegrityManifestTask>("generateIntegrityManifest") {
  corpusIndexFile.set(layout.projectDirectory.file("src/main/assets/reference-corpus/corpus-index.json"))
  sentinelMarkerFile.set(layout.projectDirectory.file("src/main/assets/bytelab_sentinel.marker"))
  outputManifest.set(layout.projectDirectory.file("src/main/assets/integrity-manifest.json"))
}

tasks.matching { it.name == "mergeDebugAssets" || it.name == "mergeReleaseAssets" }.configureEach {
  dependsOn(generateIntegrityManifest)
}

tasks.matching { it.name == "assembleRelease" || it.name == "bundleRelease" }.configureEach {
  dependsOn(verifyReleaseCertPin)
}

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  coreLibraryDesugaring(libs.desugar.jdk.libs.nio)
  implementation(platform(libs.androidx.compose.bom))
  // implementation(platform(libs.firebase.bom))
  // implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  // implementation(libs.androidx.camera.camera2)
  // implementation(libs.androidx.camera.core)
  // implementation(libs.androidx.camera.lifecycle)
  // implementation(libs.androidx.camera.view)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  // implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.coil.compose)
  implementation(libs.androidx.media3.exoplayer)
  implementation(libs.androidx.media3.ui)
  // implementation(libs.converter.moshi)
  // implementation(libs.firebase.ai)
  // Uncomment to use Firestore:
  // implementation(libs.firebase.firestore)

  // Uncomment ALL FOUR of the following dependencies together to use Firebase Auth and Google
  // Sign-In via Credential Manager:
  // implementation(libs.firebase.auth)
  // implementation(libs.androidx.credentials)
  // implementation(libs.androidx.credentials.play.services)
  // implementation(libs.googleid)
  // implementation(libs.firebase.appcheck.recaptcha)
  // implementation(libs.firebase.appcheck.debug)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.kotlinx.serialization.json)
  implementation(libs.jadx.core) {
    exclude(group = "org.slf4j", module = "slf4j-simple")
    exclude(group = "ch.qos.logback", module = "logback-classic")
  }
  implementation(libs.jadx.dex.input) {
    exclude(group = "org.slf4j", module = "slf4j-simple")
    exclude(group = "ch.qos.logback", module = "logback-classic")
  }
  implementation(libs.smali.dexlib2)
  implementation(libs.smali.baksmali)
  implementation(libs.slf4j.android)
  implementation(libs.kotlin.metadata.jvm)
  implementation(libs.shizuku.api)
  implementation(libs.shizuku.provider)
  implementation(libs.cfr)
  // implementation(libs.logging.interceptor)
  // implementation(libs.moshi.kotlin)
  // implementation(libs.okhttp)
  // implementation(libs.play.services.location)
  // implementation(libs.retrofit)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  "ksp"(libs.androidx.room.compiler)
  // "ksp"(libs.moshi.kotlin.codegen)
}
