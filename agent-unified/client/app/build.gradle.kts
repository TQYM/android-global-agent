import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
}

val generatedJavaDirFile = file("build/generated/agentlite/java")

val generateAgentLiteConfig by tasks.registering {
  val rootMod = rootProject.projectDir
  val pemFile = file("${rootMod}/assets/agentlite_sync_ca.pem")
  val devLocal = file("${rootMod}/dev.local")
  val outDir = generatedJavaDirFile
  if (pemFile.exists()) inputs.file(pemFile)
  if (devLocal.exists()) inputs.file(devLocal)
  outputs.dir(outDir)

  doLast {
    var baseUrl = "https://api.deepseek.com/v1"
    var model = "deepseek-flash"
    var syncUrl = "https://8.133.225.105:18443"
    if (devLocal.exists()) {
      devLocal.readLines(Charsets.UTF_8).forEach { raw ->
        val line = raw.trim()
        if (line.isNotEmpty() && !line.startsWith("#") && line.contains("=")) {
          val (k, vRaw) = line.split("=", limit = 2)
          val key = k.trim()
          val value = vRaw.trim().trim('"', '\'')
          if (key == "API_KEY" && value.isNotEmpty()) {
            throw GradleException("Refusing to inline API_KEY from dev.local into APK.")
          }
          if (key == "BASE_URL" && value.isNotEmpty()) baseUrl = value
          if (key == "MODEL" && value.isNotEmpty()) model = value
          if (key == "SYNC_URL" && value.isNotEmpty()) syncUrl = value
        }
      }
    }
    val pkgDir = File(outDir, "com/dsh/agentlite")
    pkgDir.mkdirs()
    pkgDir.resolve("DevConfig.java").writeText(
      """
      package com.dsh.agentlite;
      public final class DevConfig {
          public static final String API_KEY = "";
          public static final String BASE_URL = "$baseUrl";
          public static final String MODEL = "$model";
          public static final String SYNC_URL = "$syncUrl";
      }
      """.trimIndent() + "\n",
      Charsets.UTF_8
    )
    if (pemFile.exists()) {
      val lines = pemFile.readLines(Charsets.UTF_8)
      val body = lines.mapIndexed { idx, line ->
        val esc = line.replace("\\", "\\\\").replace("\"", "\\\"")
        val sep = if (idx == lines.lastIndex) ";" else " +"
        "        \"$esc\\n\"$sep"
      }.joinToString("\n")
      pkgDir.resolve("PinnedCa.java").writeText(
        "package com.dsh.agentlite;\n" +
          "public final class PinnedCa {\n" +
          "    public static final String PEM =\n" +
          body + "\n}\n",
        Charsets.UTF_8
      )
    }
  }
}

val keystoreFile = rootProject.file("debug.keystore")

android {
  namespace = "com.dsh.agentlite"
  compileSdk = 37

  defaultConfig {
    applicationId = "com.dsh.agentlite"
    minSdk = 31
    targetSdk = 34
    versionCode = 7
    versionName = "0.7.0"
  }

  signingConfigs {
    create("agentDebug") {
      storeFile = keystoreFile
      storePassword = "android"
      keyAlias = "agent"
      keyPassword = "android"
    }
  }

  buildTypes {
    debug {
      if (keystoreFile.exists()) {
        signingConfig = signingConfigs.getByName("agentDebug")
      }
    }
    release {
      isMinifyEnabled = false
      if (keystoreFile.exists()) {
        signingConfig = signingConfigs.getByName("agentDebug")
      }
    }
  }

  buildFeatures {
    compose = true
  }

  packaging {
    jniLibs {
      useLegacyPackaging = true
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }

  sourceSets {
    getByName("main") {
      manifest.srcFile("src/main/AndroidManifest.xml")
      java.directories.addAll(listOf("../src", "src/main/kotlin", "build/generated/agentlite/java"))
      res.directories.add("../res")
      assets.directories.add("../assets")
      val asrLib = rootProject.file("vendor/asr/lib")
      if (asrLib.exists()) {
        jniLibs.directories.add("../vendor/asr/lib")
      }
    }
  }

  lint {
    abortOnError = false
    checkReleaseBuilds = false
  }
}

kotlin {
  compilerOptions {
    jvmTarget.set(JvmTarget.JVM_17)
  }
}

tasks.configureEach {
  if (name == "preBuild" || (name.startsWith("compile") && (name.endsWith("JavaWithJavac") || name.endsWith("Kotlin")))) {
    dependsOn(generateAgentLiteConfig)
  }
}

dependencies {
  implementation(project(":coui"))
  implementation(platform(libs.compose.bom))
  implementation(libs.compose.ui)
  implementation(libs.compose.foundation)
  implementation(libs.compose.animation)
  implementation(libs.compose.runtime)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.core.ktx)
  implementation(libs.kotlinx.coroutines.android)
}
