plugins {
    alias(wip.plugins.kotlinMultiplatform)
    alias(wip.plugins.kotlinSerialization)
    alias(wip.plugins.androidKotlinMultiplatformLibrary)
    id("io.github.youndie.sborka.kmp")
    id("io.github.youndie.sborka.lint")
    // Mutation testing (kaputt, through sborka): nothing is instrumented until `mutationTest` is
    // named; then the lines changed since origin/main are. docs/README.md, «Mutation testing».
    id("io.github.youndie.sborka.mutation")
}

kotlin {
    // The JVM because the backend is a JVM process. Nothing here is JVM-specific, which is the point of the module
    // existing separately from `:engine` — the engine has sockets in it and a browser has none.
    jvm()

    // The remote in a browser (B-253). The common tests run here too, in Node.
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs {
        browser { testTask { enabled = false } }
        nodejs()
    }

    // The phone's app (B-203). The common tests run a second time here, on this machine's JVM,
    // against the classes Android gets.
    android {
        namespace = "io.github.youndie.kachok.wire"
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
        minSdk =
            libs.versions.android.minSdk
                .get()
                .toInt()
        withHostTest {}
    }

    sourceSets {
        commonMain.dependencies {
            implementation(wip.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(wip.kotlinx.serialization.json)
        }
        // Tables that go through two modules' code, which have to agree and do not depend on each other (B-232).
        jvmTest { resources.srcDir("src/tables/resources") }
    }
}
