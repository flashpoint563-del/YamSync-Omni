import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    alias(libs.plugins.composeCompiler)
}

// Версия приложения: тег релиза из CI (APP_VERSION, вида v1.2.3) либо appVersion из gradle.properties
val appVersion: String = providers.environmentVariable("APP_VERSION").orNull
    ?.removePrefix("v")?.takeIf { Regex("""\d+(\.\d+){1,2}(-[a-zA-Z0-9.-]+)?""").matches(it) }
    ?: providers.gradleProperty("appVersion").get()

val signingFile = providers.environmentVariable("OMNI_KEYSTORE").orNull
    ?: File(gradle.gradleUserHomeDir, "omni-release/omni.p12").absolutePath
val signingPassword = providers.environmentVariable("OMNI_STORE_PASSWORD").orNull
    ?: File(gradle.gradleUserHomeDir, "omni-release/password").takeIf { it.isFile }?.readText()?.trim()

android {
    namespace = "io.github.audiz.android"
    compileSdk = 37

    defaultConfig {
        applicationId = "io.github.audiz.yandexdownloader"
        minSdk = 24
        targetSdk = 34
        val parts = appVersion.substringBefore('-').split('.').map { it.toInt() }
        val minor = parts[1]
        val patch = parts.getOrElse(2) { 0 }
        require(parts[0] in 0..2099 && minor in 0..999 && patch in 0..999)
        versionCode = parts[0] * 1_000_000 + minor * 1000 + patch
        versionName = appVersion
    }

    signingConfigs {
        create("release") {
            storeFile = file(signingFile)
            storePassword = signingPassword
            keyAlias = "omni"
            keyPassword = signingPassword
        }
    }

    buildTypes {
        release {
            optimization {
                enable = true
            }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
        }
    }

    applicationVariants.all {
        val variant = this
        outputs.all {
            val output = this as? com.android.build.gradle.internal.api.BaseVariantOutputImpl
            val baseName = "Omni"
            output?.outputFileName = if (variant.buildType.name == "release") {
                "$baseName-$appVersion.apk"
            } else {
                "$baseName-$appVersion-debug.apk"
            }
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
        resources {
            excludes += "META-INF/AL2.0"
            excludes += "META-INF/LGPL2.1"
        }
    }
}

// 🔥 ИДЕАЛЬНОЕ РЕШЕНИЕ: Настраиваем таргет компилятора Kotlin на уровне всего подмодуля.
// Этот синтаксис на 100% распознается Kotlin 2.x, не зависит от багов AGP
// и полностью решает проблему "Inconsistent JVM Target Compatibility" между Java и Котлином!
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile>().configureEach {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
    }
}

dependencies {
    implementation(project(":shared")) {
        exclude(group = "net.java.dev.jna", module = "jna")
    }
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("net.java.dev.jna:jna:5.16.0@aar")
}
