import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// The processors Resonix is built for, and whether to build one APK for each (see `splits` below).
val abis = listOf("arm64-v8a", "armeabi-v7a", "x86_64")
val abiSplits = (findProperty("appAbiSplits") as String?) == "true"

android {
    namespace = "com.resonix.player"
    compileSdk = 37
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "com.resonix.player"
        minSdk = 26
        targetSdk = 37
        // The release workflow passes the version it was asked for (-PappVersionName=0.2.0 -PappVersionCode=7);
        // a plain build uses these two.
        versionCode = (findProperty("appVersionCode") as String?)?.toIntOrNull() ?: 1
        versionName = (findProperty("appVersionName") as String?) ?: "0.1.0"

        externalNativeBuild {
            cmake {
                cppFlags += "-std=c++17"
                arguments += listOf("-DANDROID_STL=c++_shared")
                // Which processors the native code is built for (Gradle's `splits` below must not also be
                // given `ndk.abiFilters`, so this is where the list lives for both ways of building).
                abiFilters += abis
            }
        }

        // One APK holding all three, unless the release workflow asks for one APK per processor.
        if (!abiSplits) {
            ndk {
                abiFilters += abis
            }
        }
    }

    // The release workflow passes -PappAbiSplits=true: then the build produces one APK for each processor
    // (arm64-v8a, armeabi-v7a, x86_64; each a fraction of the size) and a universal one that holds all three.
    // An ordinary build (debug, local) stays a single APK.
    splits {
        abi {
            isEnable = abiSplits
            if (abiSplits) {
                reset()
                include(*abis.toTypedArray())
                isUniversalApk = true
            }
        }
    }

    // Release signing comes from the environment (the release workflow sets these from repository
    // secrets; locally export them to build a signed release). Without them the release build is
    // simply left unsigned, exactly as before.
    val releaseKeystore: String? = System.getenv("RESONIX_KEYSTORE_PATH")
    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("RESONIX_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("RESONIX_KEY_ALIAS")
                keyPassword = System.getenv("RESONIX_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (releaseKeystore != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        debug {
            isMinifyEnabled = false
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        prefab = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.fromTarget("17")
    }
}

// Room writes the database schema of every version here; commit these files, migrations are
// written and tested against them (see data/Migrations.kt).
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.animation)
    implementation(libs.androidx.material.icons.core)
    implementation(libs.androidx.material.icons.extended)

    implementation(libs.oboe)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.documentfile)

    implementation(libs.androidx.lifecycle.viewmodel.compose)
}
