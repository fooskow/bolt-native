import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Release signing from keystore.properties (CI writes it from secrets); debug key otherwise.
// Keep the same key across releases: Android only installs an update over an app signed alike,
// which is how saves, drivers and built games survive an update.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "dev.boltnative"
    compileSdk = 35
    // CI passes the NDK the engines were built with (BOLT_NDK_VERSION): app and engines must share
    // one libc++_shared. r27 is the floor (libadrenotools, OpenRAC's std::atomic_ref needs newer).
    ndkVersion = System.getenv("BOLT_NDK_VERSION") ?: "27.2.12479018"

    defaultConfig {
        applicationId = "dev.boltnative.app"
        minSdk = 28 // libadrenotools' floor for custom Adreno drivers
        targetSdk = 35
        // CI sets these from the run number, so every release on main is newer than the last and
        // the in-app updater can compare versionCode. Local builds stay at 1 / "dev".
        versionCode = (System.getenv("BOLT_VERSION_CODE") ?: "1").toInt()
        versionName = System.getenv("BOLT_VERSION_NAME") ?: "0.1.0-dev"
        // Where the in-app updater looks for releases (Settings → Aggiornamenti).
        buildConfigField("String", "UPDATE_REPO", "\"${System.getenv("BOLT_UPDATE_REPO") ?: "fooskow/bolt-native"}\"")
        ndk { abiFilters += "arm64-v8a" }
        externalNativeBuild {
            cmake {
                arguments += listOf("-DANDROID_STL=c++_shared")
                cppFlags += "-std=c++20"
            }
        }
    }

    signingConfigs {
        if (keystoreProps.isNotEmpty()) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    sourceSets {
        getByName("main") {
            // SDL3's Java glue (org.libsdl.app.SDLActivity), fetched by scripts/fetch_engines.py.
            java.srcDir("../external/SDL/android-project/app/src/main/java")
            // Engine libraries and bundles produced by scripts/build_engines.sh.
            jniLibs.srcDir("../engines-out/jniLibs")
            assets.srcDir("../engines-out/assets")
            // SafeHouse's Java layer and its two resources (engines/safehouse/prepare_java.py), when built.
            if (rootProject.file("engines-out/safehouse/java").isDirectory) {
                java.srcDir("../engines-out/safehouse/java")
                java.srcDir("src/safehouse/java")
                res.srcDir("../engines-out/safehouse/res")
            }
        }
    }

    packaging {
        jniLibs {
            // libadrenotools installs its hooks from nativeLibraryDir: libraries must be extracted.
            useLegacyPackaging = true
            // Engines are run as programs from the native library folder; never strip their names.
            keepDebugSymbols += "**/libbolt-*.so"
            // Bolt builds these itself; an engine bundle shipping its own copy must not clash.
            pickFirsts += listOf(
                "**/libc++_shared.so", "**/libSDL3.so", "**/libSDL2.so", "**/libhook_impl.so", "**/libmain_hook.so",
                "**/libfile_redirect_hook.so", "**/libgsl_alloc_hook.so",
            )
        }
    }

    testOptions {
        unitTests.all {
            // Cross-checks against real files when present: OpenRAC's actions.json and the
            // telemetry block written by the C writer in tests/host/run.sh.
            it.systemProperty("bolt.openracActions", rootProject.file("external/openrac/launcher/actions.json").path)
            it.systemProperty("bolt.telemetryFile", "/tmp/bolt-host-tests/discs/telemetry.bin")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.navigation:navigation-compose:2.8.5")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.compose.ui:ui-tooling-preview")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
