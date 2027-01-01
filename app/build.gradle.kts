plugins {
    alias(libs.plugins.forge.android.application)
    alias(libs.plugins.forge.android.application.compose)
    alias(libs.plugins.forge.hilt)
    alias(libs.plugins.kotlin.serialization)
}

// The emulator's route to a Ledger Forge on this machine. For a deployed one, pass
// -PledgerBaseUrl=https://example.com/ (it must end with a slash).
val ledgerBaseUrl: Provider<String> =
    providers.gradleProperty("ledgerBaseUrl").orElse("http://10.0.2.2:8080/")

android {
    namespace = "dev.ledgerforge.wallet"

    buildFeatures {
        buildConfig = true
    }

    defaultConfig {
        applicationId = "dev.ledgerforge.wallet"
        versionCode = 1
        versionName = "0.1.0"

        buildConfigField("String", "LEDGER_BASE_URL", "\"${ledgerBaseUrl.get()}\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
}

abstract class CheckReleaseKeptTask : DefaultTask() {
    @get:InputFile
    abstract val usage: RegularFileProperty

    @TaskAction
    fun check() {
        // usage.txt writes a removed class as its own line. "SomeClass:" means the class stayed
        // and only unused members under it were dropped, which is not a removed class.
        val removed =
            usage
                .get()
                .asFile
                .readLines()
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("#") }
                .toSet()
        val required =
            listOf(
                "dev.ledgerforge.wallet.core.network.LedgerApi",
                "dev.ledgerforge.wallet.core.network.TransferRequestDto",
                "dev.ledgerforge.wallet.core.network.TransferRequestDto\$\$serializer",
                "dev.ledgerforge.wallet.core.network.TransferReceiptDto",
                "dev.ledgerforge.wallet.core.network.TransferReceiptDto\$\$serializer",
                "dev.ledgerforge.wallet.ForgeWalletApplication",
                "dev.ledgerforge.wallet.core.database.ForgeDatabase",
                "dev.ledgerforge.wallet.core.database.ForgeDatabase_Impl",
            )
        val hit = required.filter { it in removed }
        if (hit.isNotEmpty()) {
            throw GradleException("R8 removed symbols the release build needs: ${hit.joinToString()}")
        }
    }
}

abstract class CheckReleaseUrlTask : DefaultTask() {
    @get:Input
    abstract val url: Property<String>

    @TaskAction
    fun check() {
        if (!url.get().startsWith("https://")) {
            throw GradleException("ledgerBaseUrl must be https for release")
        }
    }
}

val checkReleaseUrl =
    tasks.register<CheckReleaseUrlTask>("checkReleaseUrl") {
        group = "verification"
        description = "Fails if a release would talk to a ledger without https."
        url.set(ledgerBaseUrl)
    }

// Both outputs that can be shipped, the APK and the store bundle, wait for the check.
tasks.configureEach {
    if (name == "packageRelease" || name == "packageReleaseBundle") {
        dependsOn(checkReleaseUrl)
    }
}

tasks.register<CheckReleaseKeptTask>("checkReleaseKept") {
    group = "verification"
    description = "Fails if R8 removed the ledger API, the transfer DTOs, the application, or the Room database."
    dependsOn("assembleRelease")
    usage.set(layout.buildDirectory.file("outputs/mapping/release/usage.txt"))
}

dependencies {
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.hilt.work)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.work.runtime)
    implementation(libs.kotlinx.serialization.json)
    implementation(projects.core.data)
    implementation(projects.core.database)
    implementation(projects.core.designsystem)
    implementation(projects.core.domain)
    implementation(projects.core.network)
    implementation(projects.feature.activity)
    implementation(projects.feature.home)
    implementation(projects.feature.send)
    ksp(libs.androidx.hilt.compiler)
    testImplementation(libs.junit4)
    testImplementation(libs.kotlin.test.junit)
}
