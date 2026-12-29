import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val signingKeystorePath: String? = providers.gradleProperty("LCLASH_KEYSTORE").orNull
val signingStorePassword: String? = providers.gradleProperty("LCLASH_STORE_PASSWORD").orNull
val signingKeyAlias: String? = providers.gradleProperty("LCLASH_KEY_ALIAS").orNull
val signingKeyPassword: String? = providers.gradleProperty("LCLASH_KEY_PASSWORD").orNull
val hasReleaseSigning = signingKeystorePath != null && signingStorePassword != null &&
    signingKeyAlias != null && signingKeyPassword != null

android {
    namespace = "com.lclash.app"
    compileSdk = 36
    ndkVersion = libs.versions.ndk.get()

    defaultConfig {
        applicationId = "com.lclash.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 14
        versionName = "0.4.1"
        resourceConfigurations += listOf("en", "zh")
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(signingKeystorePath!!)
                storePassword = signingStorePassword
                keyAlias = signingKeyAlias
                keyPassword = signingKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        jniLibs {
            // Compress native libraries inside the APK (matches FlClash); the
            // 60 MB libclash.so shrinks to ~20 MB in the downloaded package.
            useLegacyPackaging = true
        }
    }

    // Keep the bundled GEO databases (assets/data/*.dat, *.mmdb, *.metadb)
    // compressible in the APK. GeoResourceManager copies them with
    // AssetManager.open() on first launch, which supports compressed entries.
    // Storing the ~43 MB raw bundle uncompressed inflated the release APK by
    // ~28 MB; letting AAPT2 deflate it keeps all four databases available
    // offline without the download-size penalty.
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":service"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.zxing.core)
    implementation(libs.zxing.android.embedded)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.snakeyaml)
    implementation(libs.quickjs)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
