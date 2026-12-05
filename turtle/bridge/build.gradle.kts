// :turtle-bridge — the only Turtle module that touches upstream. Implements our engine seams on
// top of Metrolist's APIs and provides the Koin module the app loads after upstream's.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
}

compose.resources {
    packageOfResClass = "app.turtleplayer.bridge.generated.resources"
}

kotlin {
    android {
        namespace = "app.turtleplayer.bridge"
        compileSdk {
            version = release(37) { minorApiLevel = 1 }
        }
        minSdk = 24
        androidResources.enable = true
        compilerOptions.jvmTarget.set(JvmTarget.JVM_21)
    }

    jvm("desktop") {
        compilerOptions.jvmTarget.set(JvmTarget.JVM_21)
    }

    // iPhone and iPad. They compile only on a Mac; elsewhere Gradle skips them, but with them present
    // commonMain is compiled as truly common code, which catches a JVM-only call on any machine.
    iosArm64()
    iosSimulatorArm64()

    jvmToolchain(25)

    // Named explicitly because jvmSharedMain below is wired by hand, which turns the default off.
    applyDefaultHierarchyTemplate()

    sourceSets {
        getByName("desktopTest").dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.okhttp)
            implementation(libs.ktor.client.mock)
            // The tests open real databases; see the exclusion on :shared below.
            implementation(libs.sqlite.jdbc)
        }
        // Code for Android and desktop alike that needs the JVM itself (sockets, the platform cipher):
        // TV pairing. Upstream's :shared has the same source set for the same reason.
        val jvmSharedMain =
            create("jvmSharedMain") {
                dependsOn(commonMain.get())
            }
        androidMain.get().dependsOn(jvmSharedMain)
        getByName("desktopMain").dependsOn(jvmSharedMain)
        getByName("desktopMain").dependencies {
            // The first-launch window seed reads the Windows work area without starting AWT.
            implementation(libs.jna)
            implementation(libs.jna.platform)
        }
        iosMain.dependencies {
            // turtle.db on the SQLite upstream's iOS database already links (same catalog entry as :shared).
            implementation(libs.sqlite.bundled)
        }
        androidMain.dependencies {
            // Auto-resume after a crash or system kill presses play on our own media session.
            implementation(libs.media3.session)
            // turtle.db on bundled SQLite: the framework driver deletes a damaged file, and API 24-29 lack
            // VACUUM INTO. 2.7.1 matches the androidx.sqlite room3 resolves; the catalog's sqlite-bundled
            // is an alpha that would move every Android sqlite artifact to it.
            implementation("androidx.sqlite:sqlite-bundled:2.7.1")
            // The Storage Access Framework pickers for Turtle data backups (rememberLauncherForActivityResult).
            implementation(libs.activity)
        }
        commonMain.dependencies {
            implementation(libs.components.resources)
            implementation(libs.runtime)
            // Without upstream's whole SQLite jar, as desktopApp itself takes :shared. The desktop
            // app packs its own copy with one platform's native library, and its release check
            // fails when a second copy brings every platform's (seen on the first Windows test build).
            implementation(project(":shared")) {
                exclude(group = "org.xerial", module = "sqlite-jdbc")
            }
            api("app.turtleplayer:turtle-events")
            api("app.turtleplayer:turtle-search")
            api("app.turtleplayer:turtle-taste")
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.datetime)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.koin.core)
            // Project Gutenberg's book text (GutenbergText), through upstream's plain HTTP client.
            implementation(libs.ktor.client.core)
            // androidx.sqlite connection API for our own database (no Room code generation needed).
            implementation(libs.room.runtime)
        }
    }
}

// Opt-in LocalOriginReportProbe: the path of a copied turtle.db to report on. Never set in CI. The
// report is printed, and the probe reruns for each new copy, which Gradle cannot see as an input.
tasks.named<Test>("desktopTest") {
    // Tests never open the developer's own Turtle database or Metrolist settings: every XDG home
    // (data, config, state, cache) points into the build directory.
    val xdg = layout.buildDirectory.dir("test-xdg").get().asFile
    val homes = mapOf("XDG_DATA_HOME" to "data", "XDG_CONFIG_HOME" to "config", "XDG_STATE_HOME" to "state", "XDG_CACHE_HOME" to "cache")
    for ((variable, dir) in homes) environment(variable, xdg.resolve(dir).absolutePath)
    providers.gradleProperty("turtleOriginReportDb").orNull?.let { db ->
        systemProperty("turtleOriginReportDb", db)
        testLogging.showStandardStreams = true
        outputs.upToDateWhen { false }
    }
}

// A failed test says why in the log itself. CI's log is all there is to read without downloading the
// report, and three tests that pass on Windows failed on its Linux machine with no message (5 Dec 2026).
tasks.withType<Test>().configureEach {
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
