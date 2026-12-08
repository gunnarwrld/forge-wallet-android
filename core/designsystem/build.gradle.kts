plugins {
    alias(libs.plugins.forge.android.library)
    alias(libs.plugins.forge.android.library.compose)
    alias(libs.plugins.roborazzi)
}

android {
    namespace = "dev.ledgerforge.wallet.core.designsystem"

    testOptions.unitTests.all {
        it.systemProperties["robolectric.pixelCopyRenderMode"] = "hardware"
    }
}

// Goldens committed under src/test/snapshots. recordRoborazziDebug writes them; verifyRoborazziDebug compares.
roborazzi {
    outputDir.set(layout.projectDirectory.dir("src/test/snapshots"))
}

dependencies {
    api(platform(libs.androidx.compose.bom))
    api(libs.androidx.compose.material3)
    api(libs.androidx.compose.ui)
    api(projects.core.money)

    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
