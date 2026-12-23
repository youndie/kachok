pluginManagement {
    repositories {
        // First, and filtered: an error from any repository in front of it (Central answers GitHub
        // runners 429) fails the plugin lookup as "was not found", with no status code, though the
        // plugin is right here. See sborka's docs/migration.md.
        // Written out by hand, and it has to be: `pluginManagement` is evaluated before any settings
        // plugin is applied — including the sborka one, which is fetched through it.
        maven("https://reposilite.kotlin.website/snapshots") {
            name = "wip-snapshots"
            content {
                // One group, and it is the only one there can be. The portfolio's move to
                // `io.github.youndie` is finished: nothing this build resolves is under
                // `ru.workinprogress` any more, and a filter naming a group the server is never asked
                // about reads as a dependency that is still there.
                includeGroupByRegex("io\\.github\\.youndie.*")
            }
        }
        // The Android plugin is published only here (B-203). Filtered, so that no other plugin waits on it.
        google {
            content {
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
                includeGroupAndSubgroups("androidx")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    // Lets Gradle fetch the JDK the toolchain asks for instead of demanding it be installed first.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
    // Repositories with content filters, the shared `wip` catalog, the `.editorconfig` check.
    id("io.github.youndie.sborka.settings") version "0.5.0.162"
}

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

/**
 * AppFrame, which is published to reposilite's **releases** and nowhere else.
 *
 * `io.github.youndie.sborka.settings` declares the *snapshot* server for `io.github.youndie.*` and
 * `mavenCentral()` after it; a plain `maven(...)` here would land after both, and every request for
 * this one coordinate would pay two round trips that are required to miss — the thing sborka's own
 * repository order exists to prevent.
 *
 * `exclusiveContent` avoids the question instead of answering it: the group is resolvable **only**
 * from here, so no other repository is asked for it whatever the declaration order is.
 *
 * **By module, not by group** — it was `includeGroup("io.github.youndie")` until B-160, which made
 * *every* coordinate of that group resolvable only from the releases server, and oldge-ui is
 * published to the snapshot one. Two exclusive filters may not overlap: each one excludes what it
 * claims from every other repository, so a group-wide filter here and a module filter below would
 * leave `oldge-core` resolvable from nowhere.
 *
 * `io.github.youndie.viddik` is a different group, and no filter here claims it: sborka's settings plugin
 * finds its snapshots on reposilite, and a release on Maven Central.
 *
 * **oldge-ui, from reposilite's snapshots ([B-160](docs/backlog/B-160-oldge-ui-is-a-kit-the-window-can-wear.md)).**
 * The second kit's library is published there and nowhere else; the owner chose that over waiting
 * for a Central release (2026-10-30), which is a later and separate step. sborka's settings plugin
 * already declares the same server for `io.github.youndie.*`, filtered but not exclusive; this says
 * it again for exactly the two coordinates this build takes from it, so that where `oldge-core`
 * comes from is written here and does not depend on another plugin's filter staying as it is.
 */
dependencyResolutionManagement {
    repositories {
        exclusiveContent {
            forRepository {
                maven("https://reposilite.kotlin.website/releases") { name = "wip-releases" }
            }
            filter {
                includeModule("io.github.youndie", "appframe")
                includeModule("io.github.youndie", "appframe-desktop")
            }
        }
        exclusiveContent {
            forRepository {
                maven("https://reposilite.kotlin.website/snapshots") { name = "oldge-snapshots" }
            }
            filter {
                includeModule("io.github.youndie", "oldge-core")
                includeModule("io.github.youndie", "oldge-core-desktop")
            }
        }
    }
}

rootProject.name = "kachok"

// Phase 1: the engine (multiplatform, JVM target only for now) and the headless CLI.
// Phase 2 adds `:ui` (Compose Multiplatform, desktop + wasmJs); phase 3 adds the Android and iOS
// targets to `:engine`. See docs/research/research-architecture.md §4.
include(":engine")
include(":cli")

// Phase 2's desktop UI. It reads the engine's one `StateFlow` and sends commands through its one
// channel — the seam research D7 asked phase 1 to leave, now with something on the other side.
include(":ui")

// The contract between a client and the engine, as plain serialisable data: what a session looks
// like on the wire and what a surface can ask of it. Its own module because the browser build needs
// it and must not drag the engine — which has sockets in it — into a target that has none.
include(":wire")

// The ways in that are not a window and not a command line: the loopback socket one launch uses to
// reach the client another launch already started, and the MCP server an agent drives over it. Its
// own module because after B-117 both surfaces need both halves, and `:ui` may not depend on
// `:cli` — the UI is meant to replace that module, not consume it.
include(":control")

// A tracker and a seeding peer on localhost, so that both surfaces are tested end to end against
// the same fake instead of against one each. Test-only: nothing publishes it.
include(":swarm")

// The phone's app (B-203): a client of `:wire` and of nothing else here, because `:engine` runs on
// JDK 25 and `:ui` is written against the engine's types. Since AGP 9 the plugin that makes an APK
// refuses a multiplatform module, so `:remote-android` is the activity that shows it.
include(":remote")
include(":remote-android")
