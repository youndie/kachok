import java.util.zip.GZIPOutputStream

plugins {
    alias(wip.plugins.kotlinMultiplatform)
    alias(wip.plugins.composeMultiplatform)
    alias(wip.plugins.composeCompiler)
    alias(wip.plugins.kotlinSerialization)
    alias(wip.plugins.ksp)
    alias(libs.plugins.viddik)
    alias(wip.plugins.androidKotlinMultiplatformLibrary)
    id("io.github.youndie.sborka.kmp")
    id("io.github.youndie.sborka.lint")
    // Mutation testing, as in `:wire`: docs/README.md, «Mutation testing».
    id("io.github.youndie.sborka.mutation")
}

// The phone's app (B-203, research D20): the screens, the state behind them and the socket's client.
// `:remote-android` puts it into an APK.
kotlin {
    // For viddik, which draws the fixtures on this machine, and for running the app on a desk. Named
    // `desktop` for the reason in `ui/build.gradle.kts`.
    jvm("desktop")

    // The page that the computer serves (B-253, research D22). It is not run in a test: what is common is tested on
    // the desk, and a browser has to be a real one.
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs {
        browser {
            commonWebpackConfig { outputFileName = "remote.js" }
            testTask { enabled = false }
        }
        binaries.executable()
    }

    android {
        namespace = "io.github.youndie.kachok.remote"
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
        // Off by default in this plugin, and with it off the app has no fonts and the build is green.
        androidResources { enable = true }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(projects.wire)
            implementation(wip.kotlinx.coroutines.core)
            implementation(wip.kotlinx.serialization.json)
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.websockets)
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.ui)
            implementation(compose.components.resources)
        }
        // One engine for the phone and for the tests on a desk, so that what is tested is what runs.
        // iOS will need Darwin's (B-214), which is why it is not common.
        androidMain.dependencies {
            implementation(libs.ktor.client.okhttp)
            implementation(libs.play.services.codeScanner)
        }
        getByName("wasmJsMain").dependencies {
            implementation(libs.ktor.client.js)
        }
        getByName("desktopMain").dependencies {
            implementation(libs.ktor.client.okhttp)
            implementation(compose.desktop.currentOs)
        }
        getByName("desktopTest").resources.srcDir(rootProject.file("wire/src/tables/resources"))
        getByName("desktopTest").dependencies {
            implementation(kotlin("test"))
            implementation(wip.kotlinx.coroutines.test)
            // The computer's end of the socket. Not `:control`'s, whose connections only it can write to.
            implementation(libs.ktor.server.cio)
            implementation(libs.ktor.server.websockets)
            @OptIn(org.jetbrains.compose.ExperimentalComposeLibrary::class)
            implementation(compose.uiTest)
        }
    }
}

compose.resources {
    packageOfResClass = "io.github.youndie.kachok.remote.resources"
}

compose.desktop {
    application { mainClass = "io.github.youndie.kachok.remote.MainKt" }
}

viddik {
    // Where the goldens are recorded and nowhere else, as in `:ui`.
    verifyOnCheck.set(System.getProperty("os.name").orEmpty().startsWith("Mac"))
}

/** The page as it is served: without the map of its source, and with each file packed beside it (`WebPage`). */
abstract class PackPage : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val built: DirectoryProperty

    @get:OutputDirectory
    abstract val packed: DirectoryProperty

    @get:Inject
    abstract val files: FileSystemOperations

    @TaskAction
    fun pack() {
        val out = packed.get().asFile
        files.sync {
            from(built)
            exclude("*.map")
            into(out)
        }
        out.walk().filter { it.isFile }.toList().forEach { file ->
            object : GZIPOutputStream(file.resolveSibling("${file.name}.gz").outputStream()) {
                init {
                    def.setLevel(9)
                }
            }.use { packed -> file.inputStream().use { it.copyTo(packed) } }
        }
    }
}

// It copies the scripts beside the module and looks at the module alone, so that a change of a `@JsFun` never left it (B-257).
tasks.matching { it.name == "compileProductionExecutableKotlinWasmJsOptimize" }.configureEach {
    inputs
        .files(tasks.named("compileProductionExecutableKotlinWasmJs"))
        .withPropertyName("scripts")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}

val packPage by tasks.registering(PackPage::class) {
    description = "The page for a browser, ready to be served."
    built.set(layout.buildDirectory.dir("dist/wasmJs/productionExecutable"))
    dependsOn(tasks.named("wasmJsBrowserDistribution"))
    packed.set(layout.buildDirectory.dir("page"))
}

configurations.create("page") {
    isCanBeResolved = false
    attributes { attribute(Usage.USAGE_ATTRIBUTE, objects.named("kachok-page")) }
    outgoing.artifact(packPage.flatMap { it.packed }) { type = ArtifactTypeDefinition.DIRECTORY_TYPE }
}
