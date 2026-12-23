plugins {
    alias(wip.plugins.androidApplication)
    // No `org.jetbrains.kotlin.android`: since AGP 9 the Android plugin brings Kotlin itself.
    alias(wip.plugins.composeCompiler)
    id("io.github.youndie.sborka.base")
    id("io.github.youndie.sborka.lint")
}

// The APK (B-203): an activity, a manifest and what the manifest names. Everything else is `:remote`.
android {
    namespace = "io.github.youndie.kachok.remote.android"
    compileSdk {
        version =
            release(
                libs.versions.android.compileSdk
                    .get()
                    .toInt(),
            ) {
                minorApiLevel =
                    libs.versions.android.compileSdkMinor
                        .get()
                        .toInt()
            }
    }

    defaultConfig {
        applicationId = "io.github.youndie.kachok.remote"
        minSdk =
            libs.versions.android.minSdk
                .get()
                .toInt()
        targetSdk =
            libs.versions.android.compileSdk
                .get()
                .toInt()
        versionCode = 1
        versionName = project.version.toString()
    }

    buildFeatures { compose = true }
}

dependencies {
    implementation(projects.remote)
    implementation(libs.androidx.activity.compose)
    implementation(wip.kotlinx.coroutines.core)
}
