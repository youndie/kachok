import org.jetbrains.kotlin.gradle.dsl.JvmDefaultMode

plugins {
    alias(wip.plugins.kotlinMultiplatform)
    id("io.github.youndie.sborka.kmp")
    id("io.github.youndie.sborka.lint")
    // Mutation testing (kaputt, through sborka): nothing is instrumented until `mutationTest` is
    // named; then the lines changed since origin/main are. docs/README.md, «Mutation testing».
    id("io.github.youndie.sborka.mutation")
}

kotlin {
    // Phase 1: JVM only. The logic lives in commonMain from the start so that the Android, iOS and
    // wasmJs targets of later phases add `actual`s, not rewrites — but a target is declared only
    // when there is an implementation behind it, because a target with no `actual` is a build that
    // fails, and a target with a stub `actual` is a build that lies.
    jvm {
        compilerOptions {
            // New code, no Kotlin-1.x consumers: default methods in interfaces, no DefaultImpls.
            // `-jvm-default` is the stable form of the old `-Xjvm-default=all` (Kotlin 2.2.0).
            jvmDefault.set(JvmDefaultMode.NO_COMPATIBILITY)
            // Release builds drop the null checks on parameters and on calls into Java. The engine
            // talks to the JDK through ByteBuffer and channels, where those checks are pure cost.
            if (providers.gradleProperty("kachok.release").isPresent) {
                freeCompilerArgs.addAll("-Xno-param-assertions", "-Xno-call-assertions")
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(wip.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(wip.kotlinx.coroutines.test)
        }
        // `:wire` checks a magnet link before it is sent, and one table goes through both (B-232).
        jvmTest { resources.srcDir(rootProject.file("wire/src/tables/resources")) }
    }
}

// The build takes whichever Java 25 it finds, and on a JetBrains one a new file is sparse only with this. Both launchers
// say so as well (B-246).
tasks.withType<Test>().configureEach {
    systemProperty("jbr.java.io.use.nio", "false")
}

// Offline, on the coroutine test clock. -PbenchArgs="firstSeed lastSeed [dials [pipeline]]"
tasks.register<JavaExec>("swarmBench") {
    group = "verification"
    description = "Replays shuffled simulated peers and prints verified MiB per simulated second"
    mainClass.set("io.github.youndie.kachok.engine.runtime.SwarmRampTest")
    val testCompilation =
        kotlin.targets
            .getByName("jvm")
            .compilations
            .getByName("test")
    classpath = files(testCompilation.runtimeDependencyFiles, testCompilation.output.allOutputs)
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(java.toolchain.languageVersion.get())
        },
    )
    args = (project.findProperty("benchArgs") as String?)?.split(" ") ?: emptyList()
}

// The upload read path comparison of B-30. Not part of `build`: it takes minutes and it measures
// this machine's page cache as much as this code.
tasks.register<JavaExec>("uploadPathBench") {
    group = "verification"
    description = "Serves a file to local peers with transferTo and with a mapped segment, and compares them"
    mainClass.set("io.github.youndie.kachok.engine.storage.UploadPathBench")
    val testCompilation =
        kotlin.targets
            .getByName("jvm")
            .compilations
            .getByName("test")
    classpath = files(testCompilation.runtimeDependencyFiles, testCompilation.output.allOutputs)
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(java.toolchain.languageVersion.get())
        },
    )
    args = (project.findProperty("benchArgs") as String?)?.split(" ") ?: emptyList()
}

// B-44's probe: what ends a write that is already blocked. Not part of `build` — it deliberately
// wedges sockets and then waits on them.
tasks.register<JavaExec>("blockedWriteProbe") {
    group = "verification"
    description = "Blocks writers on an unread socket and reports what stops them"
    mainClass.set("io.github.youndie.kachok.engine.io.BlockedWriteProbe")
    val testCompilation =
        kotlin.targets
            .getByName("jvm")
            .compilations
            .getByName("test")
    classpath = files(testCompilation.runtimeDependencyFiles, testCompilation.output.allOutputs)
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(java.toolchain.languageVersion.get())
        },
    )
}

// B-100's probe: dial a real encrypted client. Not part of `build` — it needs a peer to talk to,
// and the whole point is that it is not this client on both ends.
tasks.register<JavaExec>("mseInteropProbe") {
    group = "verification"
    description = "Dials a third-party client over MSE and checks its reply decrypts"
    mainClass.set("io.github.youndie.kachok.engine.mse.MseInteropProbe")
    val testCompilation =
        kotlin.targets
            .getByName("jvm")
            .compilations
            .getByName("test")
    classpath = files(testCompilation.runtimeDependencyFiles, testCompilation.output.allOutputs)
    systemProperty("peer", providers.gradleProperty("peer").getOrElse(""))
    systemProperty("hash", providers.gradleProperty("hash").getOrElse(""))
    systemProperty("dump", providers.gradleProperty("dump").getOrElse(""))
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(java.toolchain.languageVersion.get())
        },
    )
}

// B-261's probe: what a µTP packet costs to receive and to send on this JVM. Not part of `build` —
// it is a measurement, and its number belongs to the machine it ran on.
tasks.register<JavaExec>("datagramProbe") {
    group = "verification"
    description = "Datagrams a second, and bytes allocated for each, on one virtual thread"
    mainClass.set("io.github.youndie.kachok.engine.io.DatagramProbe")
    val testCompilation =
        kotlin.targets
            .getByName("jvm")
            .compilations
            .getByName("test")
    classpath = files(testCompilation.runtimeDependencyFiles, testCompilation.output.allOutputs)
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(java.toolchain.languageVersion.get())
        },
    )
}

// B-103's probe: ask the router on this network for a port. Not part of `build` — its subject is
// somebody else's router, and there may not be one that answers.
tasks.register<JavaExec>("portMapProbe") {
    group = "verification"
    description = "Asks the default gateway to forward a port over NAT-PMP and reports what it said"
    mainClass.set("io.github.youndie.kachok.engine.nat.PortMapProbe")
    val testCompilation =
        kotlin.targets
            .getByName("jvm")
            .compilations
            .getByName("test")
    classpath = files(testCompilation.runtimeDependencyFiles, testCompilation.output.allOutputs)
    systemProperty("port", providers.gradleProperty("port").getOrElse(""))
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(java.toolchain.languageVersion.get())
        },
    )
}

// B-141's probe: join the real DHT and say how big the table gets and what a lookup finds. Not part
// of `build` — its subject is the internet.
tasks.register<JavaExec>("dhtProbe") {
    group = "verification"
    description = "Joins the public DHT, looks one info hash up, and reports the routing table"
    mainClass.set("io.github.youndie.kachok.engine.dht.DhtProbe")
    val testCompilation =
        kotlin.targets
            .getByName("jvm")
            .compilations
            .getByName("test")
    classpath = files(testCompilation.runtimeDependencyFiles, testCompilation.output.allOutputs)
    systemProperty("infoHash", providers.gradleProperty("infoHash").getOrElse(""))
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(java.toolchain.languageVersion.get())
        },
    )
}

// Prints the probe's class path, so the same classes can be run under another kernel:
// `docker run … java -cp "$(./gradlew -q :engine:probeClasspath)" …`.
tasks.register("probeClasspath") {
    val testCompilation =
        kotlin.targets
            .getByName("jvm")
            .compilations
            .getByName("test")
    val entries = files(testCompilation.runtimeDependencyFiles, testCompilation.output.allOutputs)
    doLast { println(entries.joinToString(":")) }
}
