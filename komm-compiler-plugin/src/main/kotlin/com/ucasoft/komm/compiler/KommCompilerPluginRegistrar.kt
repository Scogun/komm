package com.ucasoft.komm.compiler

import com.ucasoft.komm.compiler.plugins.KommSourcePlugin
import org.jetbrains.kotlin.backend.common.extensions.IrGenerationExtension
import org.jetbrains.kotlin.compiler.plugin.AbstractCliOption
import org.jetbrains.kotlin.compiler.plugin.CliOption
import org.jetbrains.kotlin.compiler.plugin.CliOptionProcessingException
import org.jetbrains.kotlin.compiler.plugin.CommandLineProcessor
import org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.config.CompilerConfigurationKey
import org.jetbrains.kotlin.config.messageCollector
import java.util.ServiceLoader

internal const val PLUGIN_ID = "komm"

internal val DUMP_KEY = CompilerConfigurationKey.create<Boolean>("komm.dump")

class KommCompilerPluginRegistrar : CompilerPluginRegistrar() {

    override val pluginId = PLUGIN_ID

    override val supportsK2 = true

    override fun ExtensionStorage.registerExtensions(configuration: CompilerConfiguration) {
        // The plugins are in the class path of this compiler plugin.
        val plugins = ServiceLoader.load(KommSourcePlugin::class.java, KommSourcePlugin::class.java.classLoader).toList()
        IrGenerationExtension.registerExtension(
            KommIrGenerationExtension(configuration.messageCollector, configuration.get(DUMP_KEY, false), plugins)
        )
    }
}

/** `-P plugin:komm:dump=true` prints where every property of each mapper comes from. */
class KommCommandLineProcessor : CommandLineProcessor {

    override val pluginId = PLUGIN_ID

    override val pluginOptions = listOf(
        CliOption(DUMP_OPTION, "<true|false>", "Print the source of every property for each mapper", required = false)
    )

    override fun processOption(option: AbstractCliOption, value: String, configuration: CompilerConfiguration) =
        when (option.optionName) {
            DUMP_OPTION -> configuration.put(DUMP_KEY, value.toBoolean())
            else -> throw CliOptionProcessingException("Unknown option: ${option.optionName}")
        }

    private companion object {
        const val DUMP_OPTION = "dump"
    }
}
