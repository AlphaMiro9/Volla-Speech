import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val ndkVersionPinned = "30.0.16248370"

// Release signing: keystore.properties in the project root (never committed) or VOLLA_* environment variables
// (CI secrets). Without either, release builds fall back to the shared debug key in keystore/.
val releaseSigning: Map<String, String>? = run {
    val file = rootProject.file("keystore.properties")
    val props = Properties().apply { if (file.exists()) file.inputStream().use { load(it) } }
    fun value(key: String, env: String) = props.getProperty(key) ?: System.getenv(env)
    val storeFile = value("storeFile", "VOLLA_KEYSTORE_FILE") ?: return@run null
    mapOf(
        "storeFile" to storeFile,
        "storePassword" to (value("storePassword", "VOLLA_KEYSTORE_PASSWORD") ?: error("storePassword missing")),
        "keyAlias" to (value("keyAlias", "VOLLA_KEY_ALIAS") ?: error("keyAlias missing")),
        "keyPassword" to (value("keyPassword", "VOLLA_KEY_PASSWORD") ?: error("keyPassword missing")),
    )
}
val appMinSdk = 29

android {
    namespace = "app.vollaspeech"
    compileSdk = 37
    compileSdkMinor = 2
    ndkVersion = ndkVersionPinned

    defaultConfig {
        applicationId = "app.vollaspeech"
        minSdk = appMinSdk
        targetSdk = 37
        versionCode = 14
        versionName = "0.9.5"

        ndk {
            abiFilters += providers.gradleProperty("volla.abis").get().split(',').map(String::trim)
        }
    }

    signingConfigs {
        // One debug key for every machine and CI (keystore/debug.keystore, password "android"): a build from any
        // laptop installs over one from another without uninstalling, so downloaded language packs survive.
        getByName("debug") {
            storeFile = rootProject.file("keystore/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (releaseSigning != null) {
            create("release") {
                storeFile = rootProject.file(releaseSigning.getValue("storeFile"))
                storePassword = releaseSigning.getValue("storePassword")
                keyAlias = releaseSigning.getValue("keyAlias")
                keyPassword = releaseSigning.getValue("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName(if (releaseSigning != null) "release" else "debug")
        }
        // as released (optimized, shrunk), but an app of its own: installs next to the real one for tests on a phone
        create("preview") {
            initWith(getByName("release"))
            applicationIdSuffix = ".preview"
            signingConfig = signingConfigs.getByName("debug")
            isProfileable = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        // keep native libraries uncompressed and page-aligned: loaded straight from the APK, no extraction
        jniLibs.useLegacyPackaging = false
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
    }
}

// --- Rust core -------------------------------------------------------------------------------------------------

val cargoBuild = tasks.register<CargoNdkBuild>("cargoBuild") {
    group = "build"
    description = "Builds rust/volla-core for the configured Android ABIs."
    crateDir.set(rootProject.layout.projectDirectory.dir("rust/volla-core"))
    ndkDir.set(androidComponents.sdkComponents.ndkDirectory)
    ndkVersion.set(ndkVersionPinned)
    abis.set(providers.gradleProperty("volla.abis").map { it.split(',').map(String::trim) })
    minSdk.set(appMinSdk)
    // recognition is math-heavy: the Rust core is always optimized, also in debug builds of the app
    release.set(true)
    cargoTargetDir.set(rootProject.layout.projectDirectory.dir("rust/target"))
    outputDir.set(layout.buildDirectory.dir("generated/rustJniLibs"))
}

val skipRust = providers.gradleProperty("volla.skipRust").map(String::toBoolean).getOrElse(false)

androidComponents {
    onVariants { variant ->
        if (!skipRust) {
            variant.sources.jniLibs?.addGeneratedSourceDirectory(cargoBuild, CargoNdkBuild::outputDir)
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.json) // the real one: android.jar only has stubs for unit tests
    testImplementation(libs.kotlinx.coroutines.test)
}
