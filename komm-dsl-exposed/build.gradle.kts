plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.maven.publish)
}

kotlin {
    jvmToolchain(17)
    jvm()
    sourceSets {
        jvmMain {
            dependencies {
                api(project(":komm-dsl"))
                api(libs.exposed.core)
            }
            kotlin.srcDir("src/main/kotlin")
        }
    }
}

mavenPublishing {
    publishToMavenCentral()
    signAllPublications()
    pom {
        configurePom("KOMM DSL Exposed", "Builder DSL to map Exposed ResultRow for Kotlin Object Multiplatform Mapper compiler plugin", this)
    }
}
