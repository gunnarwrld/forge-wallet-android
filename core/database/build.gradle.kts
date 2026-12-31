plugins {
    alias(libs.plugins.forge.android.library)
    alias(libs.plugins.forge.android.room)
    alias(libs.plugins.forge.hilt)
}

android {
    namespace = "dev.ledgerforge.wallet.core.database"
    // Room 2.8 exports schemas for instrumented tests, not for Robolectric unit tests.
    sourceSets["test"].assets.srcDir("$projectDir/schemas")
}

dependencies {
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.turbine)
}
