package dev.wilson.pacewatch.phone

import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import java.nio.file.Paths
import org.junit.Test

class PhoneArchitectureTest {
    private val classes by lazy {
        ClassFileImporter().importPaths(Paths.get("build/tmp/kotlin-classes/debug"))
    }

    @Test
    fun presentationCannotPerformIoOrCallPlatform() {
        noClasses()
            .that()
            .resideInAPackage("..presentation..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage(
                "android..",
                "java.io..",
                "java.net..",
                "..data..",
                "..platform..",
                "..backup..",
            )
            .check(classes)
    }

    @Test
    fun dataCannotDependOnPresentationOrWorker() {
        noClasses()
            .that()
            .resideInAPackage("..data..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage("..presentation..", "..platform..")
            .check(classes)
    }
}
