package com.ucasoft.komm.gradle

import org.gradle.api.Project
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilation
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilerPluginSupportPlugin
import org.jetbrains.kotlin.gradle.plugin.KotlinSourceSetContainer
import org.jetbrains.kotlin.gradle.plugin.SubpluginArtifact
import org.jetbrains.kotlin.gradle.plugin.SubpluginOption
import java.util.Properties

/**
 * ```
 * komm {
 *     dump.set(true)
 *     exposed.set(true)
 * }
 * ```
 */
interface KommExtension {

    /** Print where every property of each mapper comes from. The compiler reports it as info: run Gradle with `--info`. */
    val dump: Property<Boolean>

    /** Add the `komm-dsl` dependency to the main (common) source set. It is on by default. */
    val addDslDependency: Property<Boolean>

    /**
     * Map rows of Exposed tables with `rowMapper`: adds the Exposed plugin to the compiler plugin
     * and the `komm-dsl-exposed` dependency to the main JVM source set (`jvmMain` of a multiplatform project).
     */
    val exposed: Property<Boolean>
}

/** Applies the KOMM compiler plugin to every Kotlin compilation of the project and adds the builder DSL to it. */
class KommGradlePlugin : KotlinCompilerPluginSupportPlugin {

    override fun apply(target: Project) {
        val extension = target.extensions.create("komm", KommExtension::class.java)
        extension.dump.convention(false)
        extension.addDslDependency.convention(true)
        extension.exposed.convention(false)

        addToSourceSets(target, MAIN_SOURCE_SETS, extension.addDslDependency, DSL_ARTIFACT)
        addToSourceSets(target, JVM_SOURCE_SETS, extension.exposed, EXPOSED_DSL_ARTIFACT)
        // Plugins of the compiler plugin are found in its class path, which every compilation takes from here.
        target.configurations.matching { it.name == PLUGIN_CLASSPATH_CONFIGURATION_NAME }.configureEach {
            it.dependencies.addLater(getDependency(target, extension.exposed, EXPOSED_COMPILER_PLUGIN_ARTIFACT))
        }
    }

    /** Adds the artifact to the source set of the applied Kotlin plugin when the [condition] is true. */
    private fun addToSourceSets(target: Project, sourceSets: Map<String, String>, condition: Provider<Boolean>, artifact: String) =
        sourceSets.forEach { (pluginId, sourceSetName) ->
            target.plugins.withId(pluginId) {
                val kotlin = target.extensions.getByName("kotlin") as KotlinSourceSetContainer
                kotlin.sourceSets.matching { it.name == sourceSetName }.configureEach { sourceSet ->
                    target.configurations.named(sourceSet.implementationConfigurationName) { configuration ->
                        configuration.dependencies.addLater(getDependency(target, condition, artifact))
                    }
                }
            }
        }

    private fun getDependency(target: Project, condition: Provider<Boolean>, artifact: String) =
        condition.filter { it }.map { target.dependencies.create("$GROUP:$artifact:$version") }

    override fun isApplicable(kotlinCompilation: KotlinCompilation<*>) = true

    override fun getCompilerPluginId() = COMPILER_PLUGIN_ID

    override fun getPluginArtifact() = SubpluginArtifact(GROUP, COMPILER_PLUGIN_ARTIFACT, version)

    override fun applyToCompilation(kotlinCompilation: KotlinCompilation<*>): Provider<List<SubpluginOption>> {
        val project = kotlinCompilation.target.project
        val extension = project.extensions.getByType(KommExtension::class.java)
        return extension.dump.map { listOf(SubpluginOption("dump", it.toString())) }
    }

    companion object {

        const val GROUP = "com.ucasoft.komm"
        const val COMPILER_PLUGIN_ID = "komm"
        const val COMPILER_PLUGIN_ARTIFACT = "komm-compiler-plugin"
        const val DSL_ARTIFACT = "komm-dsl"
        const val EXPOSED_COMPILER_PLUGIN_ARTIFACT = "komm-compiler-plugin-exposed"
        const val EXPOSED_DSL_ARTIFACT = "komm-dsl-exposed"

        private const val PLUGIN_CLASSPATH_CONFIGURATION_NAME = "kotlinCompilerPluginClasspath"

        private val MAIN_SOURCE_SETS = mapOf(
            "org.jetbrains.kotlin.multiplatform" to "commonMain",
            "org.jetbrains.kotlin.jvm" to "main",
            "org.jetbrains.kotlin.android" to "main"
        )

        private val JVM_SOURCE_SETS = MAIN_SOURCE_SETS + ("org.jetbrains.kotlin.multiplatform" to "jvmMain")

        val version: String by lazy {
            Properties().apply {
                KommGradlePlugin::class.java.getResourceAsStream("/komm-gradle-plugin.properties").use(::load)
            }.getProperty("version")
        }
    }
}
