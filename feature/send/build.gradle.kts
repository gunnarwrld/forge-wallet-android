plugins {
    alias(libs.plugins.forge.android.feature)
}

android {
    namespace = "dev.ledgerforge.wallet.feature.send"
}

dependencies {
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.fragment)
}
