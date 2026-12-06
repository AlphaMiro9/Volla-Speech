plugins {
    alias(libs.plugins.android.application) apply false
    // Declaring the Kotlin Compose plugin here also puts KGP ${kotlin} on the build classpath, which AGP's built-in
    // Kotlin support then uses.
    alias(libs.plugins.kotlin.compose) apply false
}
