package com.ucasoft.komm.compiler

import com.ucasoft.komm.compiler.plugins.KommSourcePlugin
import org.jetbrains.kotlin.backend.common.extensions.IrGenerationExtension
import org.jetbrains.kotlin.backend.common.extensions.IrPluginContext
import org.jetbrains.kotlin.cli.common.messages.MessageCollector
import org.jetbrains.kotlin.ir.declarations.IrModuleFragment

internal class KommIrGenerationExtension(
    private val messageCollector: MessageCollector,
    private val dump: Boolean,
    private val plugins: List<KommSourcePlugin>
) : IrGenerationExtension {

    override fun generate(moduleFragment: IrModuleFragment, pluginContext: IrPluginContext) {
        moduleFragment.transform(MapperCallTransformer(pluginContext, messageCollector, dump, plugins), null)
    }
}
