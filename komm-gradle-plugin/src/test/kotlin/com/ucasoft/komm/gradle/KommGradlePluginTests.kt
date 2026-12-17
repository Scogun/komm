package com.ucasoft.komm.gradle

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import org.gradle.api.Project
import org.gradle.api.internal.project.ProjectInternal
import org.gradle.testfixtures.ProjectBuilder
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.junit.jupiter.api.Test

internal class KommGradlePluginTests {

    private val version = KommGradlePlugin.version

    @Test
    fun versionIsTheVersionOfTheBuild() {
        version.shouldBe(System.getProperty("komm.version"))
    }

    @Test
    fun addsCompilerPluginAndDslToJvmProject() {
        val project = project("org.jetbrains.kotlin.jvm")
        project.evaluate()

        project.dependencies("implementation").shouldContain("com.ucasoft.komm:komm-dsl:$version")
        project.dependencies("kotlinCompilerPluginClasspathMain")
            .shouldContain("com.ucasoft.komm:komm-compiler-plugin:$version")
        project.dependencies("kotlinCompilerPluginClasspathTest")
            .shouldContain("com.ucasoft.komm:komm-compiler-plugin:$version")
    }

    @Test
    fun addsCompilerPluginAndDslToMultiplatformProject() {
        val project = project("org.jetbrains.kotlin.multiplatform")
        project.extensions.getByType(KotlinMultiplatformExtension::class.java).apply {
            jvm()
            js { nodejs() }
        }
        project.evaluate()

        project.dependencies("commonMainImplementation").shouldContain("com.ucasoft.komm:komm-dsl:$version")
        listOf("kotlinCompilerPluginClasspathJvmMain", "kotlinCompilerPluginClasspathJsMain").forEach {
            project.dependencies(it).shouldContain("com.ucasoft.komm:komm-compiler-plugin:$version")
        }
    }

    @Test
    fun dslDependencyCanBeTurnedOff() {
        val project = project("org.jetbrains.kotlin.jvm")
        project.extensions.getByType(KommExtension::class.java).addDslDependency.set(false)
        project.evaluate()

        project.dependencies("implementation").shouldBeEmpty()
    }

    @Test
    fun exposedIsOffByDefault() {
        val project = project("org.jetbrains.kotlin.jvm")
        project.evaluate()

        project.dependencies("implementation").shouldNotContain("com.ucasoft.komm:komm-dsl-exposed:$version")
        project.dependencies("kotlinCompilerPluginClasspathMain")
            .shouldNotContain("com.ucasoft.komm:komm-compiler-plugin-exposed:$version")
    }

    @Test
    fun addsExposedPluginToJvmProject() {
        val project = project("org.jetbrains.kotlin.jvm")
        project.extensions.getByType(KommExtension::class.java).exposed.set(true)
        project.evaluate()

        project.dependencies("implementation").shouldContain("com.ucasoft.komm:komm-dsl-exposed:$version")
        listOf("kotlinCompilerPluginClasspathMain", "kotlinCompilerPluginClasspathTest").forEach {
            project.dependencies(it).shouldContain("com.ucasoft.komm:komm-compiler-plugin-exposed:$version")
        }
    }

    @Test
    fun addsExposedPluginToMultiplatformProject() {
        val project = project("org.jetbrains.kotlin.multiplatform")
        project.extensions.getByType(KotlinMultiplatformExtension::class.java).apply {
            jvm()
            js { nodejs() }
        }
        project.extensions.getByType(KommExtension::class.java).exposed.set(true)
        project.evaluate()

        project.dependencies("jvmMainImplementation").shouldContain("com.ucasoft.komm:komm-dsl-exposed:$version")
        project.dependencies("commonMainImplementation").shouldNotContain("com.ucasoft.komm:komm-dsl-exposed:$version")
        project.dependencies("kotlinCompilerPluginClasspathJvmMain")
            .shouldContain("com.ucasoft.komm:komm-compiler-plugin-exposed:$version")
    }

    @Test
    fun passesDumpOptionToCompiler() {
        val project = project("org.jetbrains.kotlin.jvm")
        project.extensions.getByType(KommExtension::class.java).dump.set(true)
        project.evaluate()

        val compilation = project.extensions.getByType(KotlinJvmProjectExtension::class.java)
            .target.compilations.getByName("main")
        val options = KommGradlePlugin().applyToCompilation(compilation).get()

        options.map { "${it.key}=${it.value}" }.shouldBe(listOf("dump=true"))
    }

    private fun project(kotlinPluginId: String) = ProjectBuilder.builder().build().also {
        it.plugins.apply(kotlinPluginId)
        it.plugins.apply("com.ucasoft.komm")
    }

    private fun Project.evaluate() = (this as ProjectInternal).evaluate()

    private fun Project.dependencies(configuration: String) =
        configurations.getByName(configuration).allDependencies.map { "${it.group}:${it.name}:${it.version}" }
}
