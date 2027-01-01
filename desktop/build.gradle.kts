import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
  alias(libs.plugins.kotlin.jvm)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.compose.multiplatform)
  alias(libs.plugins.kotlin.serialization)
  application
}

java {
  sourceCompatibility = JavaVersion.VERSION_11
  targetCompatibility = JavaVersion.VERSION_11
}

kotlin {
  compilerOptions {
    jvmTarget.set(JvmTarget.JVM_11)
  }
}

application {
  mainClass.set("com.example.desktop.ByteLabDesktopMainKt")
  applicationDefaultJvmArgs = listOf(
    "-Xmx1536m",
    "-Dskiko.renderApi=SOFTWARE",
    "-Dsun.java2d.d3d=false",
    "-Dsun.java2d.noddraw=true",
    "-Dfile.encoding=UTF-8"
  )
}

sourceSets {
  main {
    kotlin {
      srcDir("src/main/kotlin")
      srcDir("../app/src/main/java")
      include("com/example/desktop/**")
      include("com/example/core/engine/**")
      include("com/example/core/nativecore/**")
      include("com/example/core/security/**")
      include("com/example/core/sandbox/SandboxModels.kt")
      include("com/example/core/updater/UpdateModels.kt")
      exclude("com/example/core/engine/apps/**")
      exclude("com/example/core/engine/DeviceFileBrowser.kt")
      exclude("com/example/core/engine/DeviceFileTools.kt")
      exclude("com/example/core/engine/AndroidPdfReportWriter.kt")
      exclude("com/example/core/engine/OggTheoraSoftwareDecoder.kt")
      exclude("com/example/core/engine/DiagnosticBundleExporter.kt")
    }
    java {
      srcDir("src/main/java")
    }
    resources {
      srcDir("src/main/resources")
    }
  }
}

tasks.named<ProcessResources>("processResources") {
  from("../app/src/main/assets/reference-corpus/corpus-index.json") {
    into("reference-corpus")
  }
  from("../app/src/main/assets/training_corpus") {
    into("training_corpus")
  }
  from("../app/src/main/assets/threat_database") {
    include("*.txt")
    into("threat_database")
  }
  from("../app/src/main/res/mipmap-xxxhdpi/ic_launcher.png") {
    into("icons")
    rename { "bytelab.png" }
  }
  from("../app/src/main/res/drawable/bytelab_logo_v2.png") {
    into("icons")
  }
  from("../app/src/main/res/drawable/bytelab_banner_v2.png") {
    into("icons")
  }
  from("../app/src/main/res/font") {
    include("*.ttf")
    into("fonts")
  }
}

tasks.register<Sync>("prepareJpackageInput") {
  dependsOn(tasks.named("jar"))
  from(tasks.named("jar"))
  from(configurations.runtimeClasspath)
  into(layout.buildDirectory.dir("jpackage-input"))
}

dependencies {
  implementation(compose.desktop.currentOs)
  implementation("org.jetbrains.compose.material3:material3:1.9.0")
  implementation("org.jetbrains.compose.material:material-icons-extended:1.7.3")
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.kotlinx.coroutines.swing)
  implementation(libs.kotlinx.serialization.json)
  implementation(libs.smali.dexlib2)
  implementation(libs.smali.baksmali)
  implementation(libs.kotlin.metadata.jvm)
  implementation(libs.cfr)
  implementation(libs.jadx.core) {
    exclude(group = "ch.qos.logback", module = "logback-classic")
  }
  implementation(libs.jadx.dex.input) {
    exclude(group = "ch.qos.logback", module = "logback-classic")
  }

  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
}
