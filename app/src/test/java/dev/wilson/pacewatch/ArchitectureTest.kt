package dev.wilson.pacewatch

import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import java.nio.file.Paths
import org.junit.Assert.*
import org.junit.Test

class ArchitectureTest {
    private val production by lazy {
        ClassFileImporter()
            .importPaths(
                Paths.get("build/intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes"),
                Paths.get("../core/build/classes/kotlin/main"),
            )
    }

    private fun rule(from: Array<String>, to: Array<String>) =
        noClasses()
            .that()
            .resideInAnyPackage(*from)
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage(*to)
            .allowEmptyShould(false)

    @Test
    fun uiCannotReachStorageSensorsOrMutableRecorder() {
        rule(
                arrayOf("dev.wilson.pacewatch.ui.."),
                arrayOf(
                    "dev.wilson.pacewatch",
                    "dev.wilson.pacewatch.data..",
                    "dev.wilson.pacewatch.platform..",
                    "dev.wilson.pacewatch.domain..",
                    "java.io..",
                    "java.nio.file..",
                    "java.nio.channels..",
                    "java.net..",
                    "javax.net..",
                    "okhttp3..",
                    "retrofit2..",
                    "org.json..",
                    "android.content..",
                    "android.hardware..",
                    "androidx.health..",
                ),
            )
            .check(production)
    }

    @Test
    fun presentationOnlyUsesContractsAndLogic() {
        rule(
                arrayOf("dev.wilson.pacewatch.presentation.."),
                arrayOf(
                    "dev.wilson.pacewatch",
                    "dev.wilson.pacewatch.ui..",
                    "dev.wilson.pacewatch.data..",
                    "dev.wilson.pacewatch.platform..",
                    "android..",
                    "java.io..",
                    "java.nio.file..",
                    "java.nio.channels..",
                    "java.net..",
                    "javax.net..",
                    "okhttp3..",
                    "retrofit2..",
                    "org.json..",
                ),
            )
            .check(production)
    }

    @Test
    fun contractsArePlatformIndependent() {
        rule(
                arrayOf("dev.wilson.pacewatch.contracts.."),
                arrayOf(
                    "android..",
                    "androidx..",
                    "java.io..",
                    "java.nio.file..",
                    "java.net..",
                    "dev.wilson.pacewatch.domain..",
                    "dev.wilson.pacewatch.ui..",
                    "dev.wilson.pacewatch.data..",
                    "dev.wilson.pacewatch.platform..",
                    "dev.wilson.pacewatch.presentation..",
                    "org.json..",
                ),
            )
            .check(production)
    }

    @Test
    fun calculationsHaveNoPlatformOrIntegrationDependencies() {
        rule(
                arrayOf("dev.wilson.pacewatch.domain.."),
                arrayOf(
                    "android..",
                    "androidx..",
                    "java.io..",
                    "java.nio.file..",
                    "java.nio.channels..",
                    "java.net..",
                    "javax.net..",
                    "okhttp3..",
                    "retrofit2..",
                    "dev.wilson.pacewatch.data..",
                    "dev.wilson.pacewatch.platform..",
                    "dev.wilson.pacewatch.ui..",
                    "dev.wilson.pacewatch.presentation..",
                ),
            )
            .check(production)
    }

    @Test
    fun dataDoesNotDependOnPresentationOrPlatform() {
        rule(
                arrayOf("dev.wilson.pacewatch.data.."),
                arrayOf(
                    "dev.wilson.pacewatch.ui..",
                    "dev.wilson.pacewatch.presentation..",
                    "dev.wilson.pacewatch.platform..",
                ),
            )
            .check(production)
    }

    @Test
    fun platformDoesNotDependOnScreens() {
        rule(
                arrayOf("dev.wilson.pacewatch.platform.."),
                arrayOf("dev.wilson.pacewatch.ui..", "dev.wilson.pacewatch.presentation.."),
            )
            .check(production)
    }

    @Test
    fun uiAndLogicCannotReachBackupIo() {
        noClasses()
            .that()
            .resideInAnyPackage(
                "dev.wilson.pacewatch.ui..",
                "dev.wilson.pacewatch.presentation..",
                "dev.wilson.pacewatch.domain..",
                "dev.wilson.pacewatch.contracts..",
            )
            .should()
            .dependOnClassesThat()
            .resideInAPackage("dev.wilson.pacewatch.backup..")
            .check(production)
    }

    @Test
    fun enforcementRejectsForbiddenDependency() {
        val bad =
            ClassFileImporter()
                .importClasses(dev.wilson.pacewatch.boundaryfixtures.ui.BadUi::class.java)
        assertTrue(rule(arrayOf("..ui.."), arrayOf("java.io..")).evaluate(bad).hasViolation())
    }
}
