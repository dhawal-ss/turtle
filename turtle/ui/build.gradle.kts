// :turtle-ui — Shell, Turtle Player's design system and screens (Compose Multiplatform).
// Depends on :turtle-bridge for our engines and on upstream :shared for models and playback.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.time.Duration

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
}

compose.resources {
    packageOfResClass = "app.turtleplayer.ui.generated.resources"
}

kotlin {
    android {
        namespace = "app.turtleplayer.ui"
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

    // iPhone and iPad: see :turtle-bridge. This module also builds the framework Xcode links, in
    // place of the one :shared builds: :shared cannot depend on Turtle, and this module sits on top
    // of everything. It keeps upstream's name and exports :shared, so the app's Swift (`import
    // Shared`, `MetrolistPlatform`, `IosCrashRecovery`) compiles unchanged. turtle/scripts/build-ios.sh
    // points a build-time copy of the Xcode project at it.
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "Shared"
            isStatic = true
            export(project(":shared"))
            freeCompilerArgs += "-Xadd-light-debug=enable"
        }
    }

    jvmToolchain(25)

    sourceSets {
        // Pure state logic behind Shell's layouts (desktop panel, Explore anchoring, mix snapshots).
        // Runs locally (./gradlew :turtle-ui:desktopTest); CI (turtle-verify.yml) runs them on every push.
        getByName("desktopTest").dependencies {
            implementation(kotlin("test"))
            // Headless screenshot harness (src/desktopTest/.../shot): Compose's UI test runner on Skia,
            // no window, no network.
            implementation("org.jetbrains.compose.ui:ui-test:${libs.versions.compose.get()}")
            // Dispatchers.Main, as in the desktop app (Shell launches some work on it).
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:${libs.versions.kotlinxCoroutines.get()}")
            // In-memory Settings (MapSettings), so tests never write the machine's own preferences.
            implementation(libs.multiplatform.settings.test)
            // Tests that open a database; see the exclusion on :shared below.
            implementation(libs.sqlite.jdbc)
        }
        iosMain.dependencies {
            // Exported from the framework above, which needs it as an api dependency here.
            api(project(":shared"))
        }
        androidMain.dependencies {
            // TvSignInActivity, the phone's half of signing a TV in: setContent and the permission launcher.
            implementation(libs.activity)
        }
        commonMain.dependencies {
            // Without upstream's whole SQLite jar, as in turtle-bridge: the desktop app packs its own.
            implementation(project(":shared")) {
                exclude(group = "org.xerial", module = "sqlite-jdbc")
            }
            api(project(":turtle-bridge"))
            implementation(libs.runtime)
            implementation(libs.foundation)
            implementation(libs.material3)
            implementation(libs.ui)
            implementation(libs.components.resources)
            implementation(libs.coil)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.koin.core)
        }
    }
}

// A deadlocked screenshot test must fail the run, not hold it (one held a run for 100 minutes on
// 4 Dec 2026). The whole suite takes a few minutes.
tasks.withType<Test>().configureEach {
    // Tests never open the developer's own Turtle settings or library (as in turtle-bridge).
    val xdg = layout.buildDirectory.dir("test-xdg").get().asFile
    val homes = mapOf("XDG_DATA_HOME" to "data", "XDG_CONFIG_HOME" to "config", "XDG_STATE_HOME" to "state", "XDG_CACHE_HOME" to "cache")
    for ((variable, dir) in homes) environment(variable, xdg.resolve(dir).absolutePath)
    timeout.set(Duration.ofMinutes(20))
    // A failed test says why in the log itself, which is all CI leaves to read without its report.
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
