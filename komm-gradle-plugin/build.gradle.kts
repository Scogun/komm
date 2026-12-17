plugins {
    `java-gradle-plugin`
    id("org.jetbrains.kotlin.jvm")
    alias(libs.plugins.maven.publish)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    compileOnly(kotlin("gradle-plugin"))

    testImplementation(kotlin("gradle-plugin"))
    testImplementation(kotlin("test"))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotest.assertions)
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

gradlePlugin {
    plugins {
        create("komm") {
            id = "com.ucasoft.komm"
            implementationClass = "com.ucasoft.komm.gradle.KommGradlePlugin"
            displayName = "KOMM Gradle Plugin"
            description = "Applies the compiler plugin of Kotlin Object Multiplatform Mapper"
        }
    }
}

tasks.processResources {
    // The plugin adds the compiler plugin and the DSL of its own version.
    val version = project.version.toString()
    inputs.property("version", version)
    filesMatching("komm-gradle-plugin.properties") {
        expand("version" to version)
    }
}

tasks.test {
    useJUnitPlatform()
    systemProperty("komm.version", project.version.toString())
    reports {
        junitXml.required.set(true)
    }
}

// The other modules are multiplatform ones: `allTest` runs the tests of the whole build.
tasks.register("allTest") {
    group = "verification"
    dependsOn(tasks.test)
}

mavenPublishing {
    publishToMavenCentral()
    signAllPublications()
    pom {
        configurePom("KOMM Gradle Plugin", "Gradle plugin for the compiler plugin of Kotlin Object Multiplatform Mapper", this)
    }
}
