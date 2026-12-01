import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.application")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
}

val localKeystoreProps = Properties().apply {
    val propFile = rootProject.file("keystore.properties")
    if (propFile.exists()) {
        propFile.inputStream().use { load(it) }
    }
}

fun envOrProp(envKeys: List<String>, propKey: String): String? {
    for (k in envKeys) {
        val v = System.getenv(k)?.trim()
        if (!v.isNullOrEmpty()) return v
    }
    val pv = localKeystoreProps.getProperty(propKey)?.trim()
    return if (!pv.isNullOrEmpty()) pv else null
}

val resolvedVersionCode: Int = (
    System.getenv("APP_VERSION_CODE")
        ?: System.getenv("BUILD_NUM")
        ?: System.getenv("CM_BUILD_NUMBER")
        ?: System.getenv("GITHUB_RUN_NUMBER")
    )?.trim()?.toIntOrNull()?.coerceAtLeast(1) ?: 1

val resolvedVersionName: String = (
    System.getenv("APP_VERSION_NAME")
        ?: System.getenv("APP_VERSION")
        ?: System.getenv("CM_BUILD_VERSION")
    )?.trim()?.takeIf { it.isNotEmpty() } ?: "1.0.0"

kotlin {
    androidTarget {
        @OptIn(ExperimentalKotlinGradlePluginApi::class)
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    listOf(
        iosX64(),
        iosArm64(),
        iosSimulatorArm64()
    ).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "ComposeApp"
            isStatic = true
        }
    }

    sourceSets {
        androidMain.dependencies {
            implementation(compose.preview)
            implementation("androidx.activity:activity-compose:1.9.3")
            implementation("androidx.credentials:credentials:1.3.0")
            implementation("androidx.credentials:credentials-play-services-auth:1.3.0")
        }
        commonMain.dependencies {
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.materialIconsExtended)
            implementation(compose.ui)
            implementation(compose.components.resources)
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
        }
    }
}

android {
    namespace = "cz.mares.prekladac"
    compileSdk = 36

    defaultConfig {
        applicationId = "cz.mares.prekladac"
        minSdk = 24
        targetSdk = 36
        versionCode = resolvedVersionCode
        versionName = resolvedVersionName
    }

    val ksPath = envOrProp(listOf("CM_KEYSTORE_PATH", "ANDROID_KEYSTORE_PATH", "KEYSTORE_PATH"), "storeFile")
    val ksPass = envOrProp(listOf("CM_KEYSTORE_PASSWORD", "ANDROID_KEYSTORE_PASSWORD", "KEYSTORE_PASSWORD"), "storePassword")
    val keyAliasVal = envOrProp(listOf("CM_KEY_ALIAS", "ANDROID_KEY_ALIAS", "KEY_ALIAS"), "keyAlias")
    val keyPassVal = envOrProp(listOf("CM_KEY_PASSWORD", "ANDROID_KEY_PASSWORD", "KEY_PASSWORD"), "keyPassword")
    val ksFile = ksPath?.let { file(it) }
    val hasValidReleaseKeystore = ksFile != null && ksFile.exists() && !ksPass.isNullOrEmpty() && !keyAliasVal.isNullOrEmpty()

    signingConfigs {
        if (hasValidReleaseKeystore) {
            create("release") {
                storeFile = ksFile
                storePassword = ksPass
                keyAlias = keyAliasVal
                keyPassword = keyPassVal ?: ksPass
            }
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = if (hasValidReleaseKeystore) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
