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
                implementation(project(":komm-annotations"))
                implementation(project(":komm-plugins-core"))
                implementation(libs.ksp.processor)
                implementation(libs.kotlin.poet.ksp)
                implementation(libs.classgraph)
            }
            kotlin.srcDir("src/main/kotlin")
            resources.srcDir("src/main/resources")
        }
        jvmTest {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.kotlin.compile.testing.ksp)
                implementation(libs.junit.jupiter)
                implementation(libs.kotest.assertions)
                implementation(kotlin("reflect"))
            }
            kotlin.srcDir("src/test/kotlin")
            languageSettings.optIn("org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi")
        }
    }
}

// TODO Remove this workaround when https://youtrack.jetbrains.com/issue/KT-92341 is fixed
kover {
    currentProject {
        instrumentation {
            excludedClasses.add("org.jetbrains.kotlin.KtNodeTypes")
        }
    }
}

mavenPublishing {
    publishToMavenCentral()
    signAllPublications()
    pom {
        configurePom("KOMM Processor", "Kotlin Object Multiplatform Mapper Processor", this)
    }
}