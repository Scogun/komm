package com.ucasoft.komm.compiler

import org.jetbrains.kotlin.backend.common.extensions.IrPluginContext
import org.jetbrains.kotlin.builtins.StandardNames
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrFunctionReference
import org.jetbrains.kotlin.ir.expressions.IrGetValue
import org.jetbrains.kotlin.ir.expressions.IrRichFunctionReference
import org.jetbrains.kotlin.ir.symbols.IrSimpleFunctionSymbol
import org.jetbrains.kotlin.ir.types.IrType
import org.jetbrains.kotlin.ir.types.typeOrNull
import org.jetbrains.kotlin.ir.util.functions
import org.jetbrains.kotlin.ir.util.hasAnnotation
import org.jetbrains.kotlin.ir.util.isFunction
import org.jetbrains.kotlin.ir.util.isFunctionMarker
import org.jetbrains.kotlin.ir.util.isKFunction
import org.jetbrains.kotlin.ir.util.render

/**
 * A function given to `use(...)`, which another mapper usually is: it converts values of [parameterType]
 * into values of [returnType]. The [handle] is the expression which gives the function.
 */
internal class UsedFunction(
    val handle: IrExpression,
    val name: String,
    val parameterType: IrType,
    val returnType: IrType,
    /** The type of the context which the function takes, or null when it takes only a value. */
    val contextType: IrType?,
    /** `Context.(Value) -> Result` and not `(Value, Context) -> Result`. */
    val contextFirst: Boolean,
    /** `invoke` of the function type. */
    val invoke: IrSimpleFunctionSymbol
) {

    /** `toAddress(value)` */
    fun describe(value: String) = when {
        contextType == null -> "$name($value)"
        contextFirst -> "$name(context, $value)"
        else -> "$name($value, context)"
    }
}

/** Reads the functions of `use(...)` of a mapper whose context is of [mapperContextType], when it has one. */
internal class UsedFunctionsReader(
    private val context: IrPluginContext,
    private val classes: IrClasses,
    private val reporter: Reporter,
    private val mapperContextType: IrType?
) {

    fun read(handles: List<IrExpression>) = handles.mapIndexedNotNull { index, handle -> read(handle, index) }

    private fun read(handle: IrExpression, index: Int): UsedFunction? {
        val type = classes.findSuperType(handle.type) { (it.isFunction() || it.isKFunction()) && !it.isFunctionMarker() }
        val types = type?.arguments.orEmpty().map { it.typeOrNull }
        if (types.size !in 2..3 || types.any { it == null }) {
            reporter.error(
                handle,
                "A function of use(...) has to take a value, or a value and the context of the mapper: " +
                        "(Value) -> Result or (Value, Context) -> Result."
            )
            return null
        }

        val name = getName(handle) ?: "<function ${index + 1}>"
        val contextFirst = handle.type.hasAnnotation(StandardNames.FqNames.extensionFunctionType)
        val contextType = when {
            types.size == 2 -> null
            contextFirst -> types[0]
            else -> types[1]
        }
        if (contextType != null && !classes.isSubtype(mapperContextType ?: context.irBuiltIns.unitType, contextType)) {
            val mapperContext = mapperContextType?.let { "the context of the mapper is ${it.render()}" } ?: "the mapper has no context"
            // The function still takes part in the mapping, so its values get no more errors because of this one.
            reporter.error(handle, "$name takes a context of ${contextType.render()}, but $mapperContext.")
        }

        return UsedFunction(
            handle,
            name,
            types[if (contextType != null && contextFirst) 1 else 0]!!,
            types.last()!!,
            contextType,
            contextFirst,
            context.irBuiltIns.functionN(types.size - 1).functions.first { it.name.asString() == "invoke" }.symbol
        )
    }

    /** The name of the property, the variable or the function which the expression refers to. */
    private fun getName(handle: IrExpression) = when (handle) {
        is IrCall -> handle.symbol.owner.let { it.correspondingPropertySymbol?.owner?.name ?: it.name }
        is IrGetValue -> handle.symbol.owner.name
        is IrFunctionReference -> handle.symbol.owner.name
        is IrRichFunctionReference -> handle.reflectionTargetSymbol?.owner?.name
        else -> null
    }?.takeUnless { it.isSpecial }?.asString()
}
