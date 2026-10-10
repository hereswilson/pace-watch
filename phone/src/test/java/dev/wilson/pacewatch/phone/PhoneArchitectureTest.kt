package dev.wilson.pacewatch.phone

import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import java.nio.file.Paths
import org.junit.Test

class PhoneArchitectureTest {
    private val classes by lazy {
        ClassFileImporter()
            .importPaths(
                Paths.get("build/intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes")
            )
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
            .allowEmptyShould(false)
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
            .allowEmptyShould(false)
            .check(classes)
    }
}
