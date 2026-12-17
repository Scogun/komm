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
            dependencies {
                implementation(project(":komm-logic"))
                // The plugin runs inside the compiler of exactly this Kotlin version.
                compileOnly(libs.kotlin.compiler.embeddable)
            }
            kotlin.srcDir("src/main/kotlin")
            resources.srcDir("src/main/resources")
        }
        jvmTest {
            dependencies {
                implementation(project(":komm-dsl"))
                // The acceptance test compares the builder DSL with the annotation processor.
                implementation(project(":komm-annotations"))
                implementation(project(":komm-processor"))
                implementation(kotlin("test"))
                implementation(libs.kotlin.compiler.embeddable)
                implementation(libs.kotlin.compile.testing)
                implementation(libs.kotlin.compile.testing.ksp)
                implementation(libs.junit.jupiter)
                implementation(libs.kotest.assertions)
            }
            kotlin.srcDir("src/test/kotlin")
            resources.srcDir("src/test/resources")
        }
        all {
            languageSettings.optIn("org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi")
            languageSettings.optIn("org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI")
        }
    }
}

mavenPublishing {
    publishToMavenCentral()
    signAllPublications()
    pom {
        configurePom("KOMM Compiler Plugin", "Kotlin compiler plugin for the builder DSL of Kotlin Object Multiplatform Mapper", this)
    }
}
