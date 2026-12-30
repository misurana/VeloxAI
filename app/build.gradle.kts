import java.net.URL
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// No API key is embedded in the app: the user enters their own key in Settings → Gemini API.

// Pack the model in the APK. No runtime model download or API key.
val speakerDir = layout.buildDirectory.dir("ownerVoice")
val speakerLib = speakerDir.map { it.file("sherpa-onnx-1.12.21.aar") }
val speakerAssets = speakerDir.map { it.dir("assets") }
val prepareVoice by tasks.registering {
    val aar = speakerLib.get().asFile
    val model = speakerAssets.get().file("owner.onnx").asFile
    outputs.files(aar, model)
    doLast {
        fun fetch(destination: File, address: String) {
            destination.parentFile.mkdirs()
            val temp = File(destination.parentFile, destination.name + ".part")
            val connection = URL(address).openConnection().apply {
                connectTimeout = 30000
                readTimeout = 120000
            }
            connection.getInputStream().use { stream -> temp.outputStream().use { stream.copyTo(it) } }
            check(temp.length() > 1_000_000 && (connection.contentLengthLong < 0 || connection.contentLengthLong == temp.length()))
            temp.copyTo(destination, overwrite = true)
            temp.delete()
        }
        fetch(aar, "https://huggingface.co/csukuangfj/sherpa-onnx-libs/resolve/main/android/aar/sherpa-onnx-1.12.21.aar")
        fetch(model, "https://github.com/k2-fsa/sherpa-onnx/releases/download/speaker-recongition-models/3dspeaker_speech_eres2net_base_sv_zh-cn_3dspeaker_16k.onnx")
    }
}
tasks.named("preBuild") { dependsOn(prepareVoice) }

android {
    sourceSets["main"].assets.srcDir(speakerAssets)
    androidResources { noCompress += "onnx" }
    namespace = "com.velox.ai"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.velox.ai"
        minSdk = 24
        targetSdk = 35
        versionCode = 21
        versionName = "1.20.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables { useSupportLibrary = true }
        // No built-in key: the user enters their own Gemini API key in Settings.
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            applicationIdSuffix = ".debug"
            }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Replace with your real keystore before publishing.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources.excludes += setOf(
            "/META-INF/{AL2.0,LGPL2.1}",
            "META-INF/LICENSE.md",
            "META-INF/LICENSE-notice.md"
        )
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(files(speakerLib).builtBy(prepareVoice))
    val composeBom = platform(libs.androidx.compose.bom)
    implementation(composeBom)
    androidTestImplementation(composeBom)

    // Core / lifecycle
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    // Compose
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.hilt.navigation.compose)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    // Room
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // Security (EncryptedSharedPreferences for the API key)
    implementation(libs.androidx.security.crypto)

    // Hilt
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    // Coroutines + serialization (Gemini REST payloads)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    // Networking (Gemini API)
    implementation(libs.okhttp)

    // Images (chat attachments)
    implementation(libs.coil.compose)
    implementation(libs.coil.gif)
    implementation(libs.haze)          // backdrop blur for the liquid-glass nav pill

    // Tests
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}
