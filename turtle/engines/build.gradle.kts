import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

plugins {
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}

subprojects {
    group = "app.turtleplayer"
    version = "0.1.0"

    pluginManager.apply("org.jetbrains.kotlin.multiplatform")

    extensions.configure<KotlinMultiplatformExtension> {
        // One JVM target serves both desktop and Android (Android consumes JVM variants of KMP libraries).
        // iPhone and iPad. They compile only on a Mac; on Windows and Linux Gradle skips them, but
        // their presence makes commonMain compile as truly common code (compileCommonMainKotlinMetadata),
        // which is what catches a JVM-only call before a Mac ever sees it.
        jvm {
            compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
        }
        iosArm64()
        iosSimulatorArm64()
        compilerOptions {
            allWarningsAsErrors.set(false)
            freeCompilerArgs.add("-Xexpect-actual-classes")
        }
    }

    tasks.withType<Test>().configureEach {
        testLogging {
            events("failed")
            exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        }
    }
}
