import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
  alias(libs.plugins.kotlin.jvm)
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
    "-Dsun.java2d.d3d=false",
    "-Dsun.java2d.noddraw=true"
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
      exclude("com/example/core/engine/apps/**")
      exclude("com/example/core/engine/DeviceFileBrowser.kt")
      exclude("com/example/core/engine/DeviceFileTools.kt")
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
  from("../app/src/main/res/mipmap-xxxhdpi/ic_launcher.png") {
    into("icons")
    rename { "bytelab.png" }
  }
}

tasks.register<Sync>("prepareJpackageInput") {
  dependsOn(tasks.named("jar"))
  from(tasks.named("jar"))
  from(configurations.runtimeClasspath)
  into(layout.buildDirectory.dir("jpackage-input"))
}

dependencies {
  implementation(libs.kotlinx.coroutines.core)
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
