import org.jetbrains.kotlin.gradle.targets.js.npm.tasks.KotlinNpmInstallTask
import org.jetbrains.kotlin.gradle.targets.js.npm.tasks.KotlinToolingSetupTask

plugins {
    // Declared here with `apply false` so the versions are named once and the modules ask by bare id.
    // Asking for a version in a module as well is refused when the root applies a plugin from the
    // same jar: "plugin is already on the classpath with an unknown version".
    alias(wip.plugins.kotlinMultiplatform) apply false
    alias(wip.plugins.kotlinJvm) apply false
    alias(wip.plugins.androidKotlinMultiplatformLibrary) apply false
    alias(wip.plugins.androidApplication) apply false
    alias(libs.plugins.sborkaBase) apply false
    alias(libs.plugins.sborkaTest) apply false
    alias(libs.plugins.sborkaKmp) apply false
    alias(libs.plugins.sborkaLint) apply false
    alias(libs.plugins.sborkaMutation) apply false
    // Two modules draw fixtures, and the plugin keeps one build service for both: loaded by each on its
    // own, it was two classes of one name and `viddikLoop` had no service in the second module.
    // With KSP beside it, which it configures.
    alias(wip.plugins.ksp) apply false
    alias(libs.plugins.viddik) apply false
}

// One yarn at a time. A build for a browser runs it twice, from two tasks of this project, and the second waits for the
// first on a socket that Node closes after a minute; it then ends well and has installed nothing.
abstract class YarnLane : BuildService<BuildServiceParameters.None>

val yarnLane = gradle.sharedServices.registerIfAbsent("yarnLane", YarnLane::class) { maxParallelUsages.set(1) }
tasks.withType<KotlinNpmInstallTask>().configureEach { usesService(yarnLane) }
tasks.withType<KotlinToolingSetupTask>().configureEach { usesService(yarnLane) }
