plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val ndkVersionPinned = "30.0.16248370"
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
        versionCode = 3
        versionName = "0.3.0"

        ndk {
            abiFilters += providers.gradleProperty("volla.abis").get().split(',').map(String::trim)
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Sign with your own key for distribution; the debug key keeps `assembleRelease` installable locally.
            signingConfig = signingConfigs.getByName("debug")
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
    testImplementation(libs.kotlinx.coroutines.test)
}
