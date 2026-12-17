package com.ucasoft.komm.compiler.plugins

import org.jetbrains.kotlin.backend.common.extensions.IrPluginContext
import org.jetbrains.kotlin.ir.builders.IrBuilderWithScope
import org.jetbrains.kotlin.ir.declarations.IrClass
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.types.IrType

/**
 * Lets the KOMM compiler plugin map from a source which is not a class with properties, e.g. from a row of a database table.
 *
 * A plugin comes with its own function which declares a mapper, as `mapper` of `komm-dsl` does. The function takes
 * the same arguments: constant `tryAutoCast` and `allowNotNullAssertion`, and `block` with the rules
 * of the type `RulesBuilder<P, S, D, C>.() -> Unit`. It returns the function type `(S) -> D`, or `(S, C) -> D` with a context.
 * The compiler plugin replaces a call of the function with the mapping function, which reads the properties
 * of the source as the plugin says.
 *
 * Implementations are loaded with [java.util.ServiceLoader] from the class path of the compiler plugin,
 * so a plugin lists them in `META-INF/services/com.ucasoft.komm.compiler.plugins.KommSourcePlugin`.
 *
 * The IR API of the Kotlin compiler is not stable: a plugin works with the Kotlin version of the KOMM compiler plugin only.
 */
interface KommSourcePlugin {

    /**
     * Returns the source of the mapper which the [call] declares, or null when the [call] is not a mapper of this plugin.
     * It is asked about every function call of a module, except `mapper` of `komm-dsl`.
     *
     * @throws MapperSourceException when the call is a mapper of this plugin which can not be built.
     */
    fun getSource(call: IrCall, context: IrPluginContext): MapperSource?
}

/** What a mapper declared with a function of a plugin maps from and into. */
class MapperSource(
    /** The name of the source in messages, e.g. the name of a table class. */
    val name: String,
    /** The type of the value which the mapping function takes: `S`. */
    val parameterType: IrType,
    /** The type which the mapping function creates: `D`. */
    val destinationType: IrType,
    /** The type of the context which the mapping function takes after the source, if it does: `C`. */
    val contextType: IrType?,
    /** The properties which a destination property can be mapped from by its name or with `from Source::property`. */
    val properties: List<SourceProperty>,
    /** The classes which the mapping depends on: when one of them changes, the file of the mapper is compiled again. */
    val dependsOn: List<IrClass> = emptyList()
)

/** A named value of the [type] which can be read from the source. */
abstract class SourceProperty(val name: String, val type: IrType) {

    /** Builds the expression which reads the property. The [source] is the value which the mapping function takes. */
    abstract fun read(builder: IrBuilderWithScope, source: IrExpression): IrExpression
}

/** A mapper of a plugin can not be built. The [message] is reported as a compilation error at the mapper. */
class MapperSourceException(message: String) : Exception(message)
