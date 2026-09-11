import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.gradle.testing.jacoco.plugins.JacocoPluginExtension
import org.gradle.testing.jacoco.tasks.JacocoReport

plugins {
    jacoco
    id("com.diffplug.spotless") version "7.0.2"
    id("com.google.devtools.ksp") version "2.1.20-2.0.1" apply false
    id("com.android.application") version "8.9.2" apply false
    id("org.jetbrains.kotlin.jvm") version "2.1.20" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.20" apply false
    id("org.jetbrains.kotlin.android") version "2.1.20" apply false
}

spotless {
    kotlin {
        target("*/src/**/*.kt")
        ktfmt("0.54").kotlinlangStyle()
    }
    kotlinGradle {
        target("*.gradle.kts", "*/build.gradle.kts")
        ktfmt("0.54").kotlinlangStyle()
    }
}

subprojects {
    apply(plugin = "jacoco")
    extensions.configure<JacocoPluginExtension> { toolVersion = "0.8.13" }
    tasks.withType<Test>().configureEach {
        testLogging {
            events("failed", "skipped")
            exceptionFormat = TestExceptionFormat.FULL
        }
        // Timing reports run explicitly; they are not correctness pass counts.
        if (!providers.gradleProperty("diagnostics").isPresent) exclude("**/PerformanceProbeTest*")
    }
}

jacoco { toolVersion = "0.8.13" }

tasks.register<JacocoReport>("coverageReport") {
    dependsOn(":core:test", ":backup:test", ":app:testDebugUnitTest", ":phone:testDebugUnitTest")
    executionData(
        files(
            "core/build/jacoco/test.exec",
            "backup/build/jacoco/test.exec",
            "app/build/outputs/unit_test_code_coverage/debugUnitTest/testDebugUnitTest.exec",
            "phone/build/outputs/unit_test_code_coverage/debugUnitTest/testDebugUnitTest.exec",
        )
    )
    sourceDirectories.setFrom(
        files(
            "core/src/main/kotlin",
            "backup/src/main/kotlin",
            "app/src/main/java",
            "phone/src/main/java",
        )
    )
    classDirectories.setFrom(
        files(
            fileTree("core/build/classes/kotlin/main"),
            fileTree("backup/build/classes/kotlin/main"),
            fileTree("app/build/tmp/kotlin-classes/debug") {
                exclude("**/PreviewActivity*", "**/R.class", "**/R$*.class", "**/BuildConfig.class")
            },
            fileTree("phone/build/tmp/kotlin-classes/debug") {
                exclude("**/PreviewActivity*", "**/R.class", "**/R$*.class", "**/BuildConfig.class")
            },
        )
    )
    reports {
        html.required.set(true)
        xml.required.set(true)
    }
}

tasks.register("verify") {
    group = "verification"
    description = "Format, JVM correctness/boundaries, coverage, both APK builds and Android lint."
    dependsOn(
        "spotlessCheck",
        "coverageReport",
        ":app:assembleDebug",
        ":phone:assembleDebug",
        ":app:lintDebug",
        ":phone:lintDebug",
    )
}
