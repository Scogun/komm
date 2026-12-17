import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlinx.kover)
    alias(libs.plugins.maven.publish)
}

kotlin {
    jvmToolchain(17)
    jvm {
        tasks.withType<Test> {
            useJUnitPlatform()
            reports {
                junitXml.required.set(true)
            }
        }
    }
    sourceSets {
        jvmMain {
            kotlin.srcDir("src/main/kotlin")
        }
        jvmTest {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.junit.jupiter)
                implementation(libs.kotest.assertions)
            }
            kotlin.srcDir("src/test/kotlin")
        }
    }
}

// This module is loaded both by the KSP processor and inside the Kotlin compiler (compiler plugin),
// so it stays on the standard library only and on a conservative language/API level.
kotlin.targets.configureEach {
    compilations.matching { it.name == "main" }.configureEach {
        compileTaskProvider.configure {
            compilerOptions {
                languageVersion.set(KotlinVersion.KOTLIN_2_2)
                apiVersion.set(KotlinVersion.KOTLIN_2_2)
            }
        }
    }
}

mavenPublishing {
    publishToMavenCentral()
    signAllPublications()
    pom {
        configurePom("KOMM Logic", "Frontend independent mapping rules for Kotlin Object Multiplatform Mapper", this)
    }
}
