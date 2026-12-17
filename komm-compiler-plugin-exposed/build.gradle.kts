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
                implementation(project(":komm-compiler-plugin"))
                // The plugin runs inside the compiler of exactly this Kotlin version. It knows Exposed by names only.
                compileOnly(libs.kotlin.compiler.embeddable)
            }
            kotlin.srcDir("src/main/kotlin")
            resources.srcDir("src/main/resources")
        }
        jvmTest {
            dependencies {
                implementation(project(":komm-dsl-exposed"))
                implementation(kotlin("test"))
                implementation(libs.kotlin.compiler.embeddable)
                implementation(libs.kotlin.compile.testing)
                implementation(libs.junit.jupiter)
                implementation(libs.kotest.assertions)
            }
            kotlin.srcDir("src/test/kotlin")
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
        configurePom("KOMM Compiler Plugin Exposed", "Plugin to map Exposed ResultRow for the compiler plugin of Kotlin Object Multiplatform Mapper", this)
    }
}
