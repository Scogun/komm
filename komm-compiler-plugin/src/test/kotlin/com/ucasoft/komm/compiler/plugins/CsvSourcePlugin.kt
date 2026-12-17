package com.ucasoft.komm.compiler.plugins

import org.jetbrains.kotlin.backend.common.extensions.IrPluginContext
import org.jetbrains.kotlin.ir.builders.IrBuilderWithScope
import org.jetbrains.kotlin.ir.builders.irCall
import org.jetbrains.kotlin.ir.builders.irGetObject
import org.jetbrains.kotlin.ir.declarations.IrClass
import org.jetbrains.kotlin.ir.declarations.IrSimpleFunction
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.types.IrSimpleType
import org.jetbrains.kotlin.ir.types.IrType
import org.jetbrains.kotlin.ir.types.classOrNull
import org.jetbrains.kotlin.ir.types.isInt
import org.jetbrains.kotlin.ir.types.typeOrNull
import org.jetbrains.kotlin.ir.util.functions
import org.jetbrains.kotlin.ir.util.isObject
import org.jetbrains.kotlin.ir.util.kotlinFqName
import org.jetbrains.kotlin.ir.util.properties

/**
 * A plugin of the tests: `csvMapper<Header, Destination>()` maps a line of values, `List<String>`.
 * The `Int` properties of the `Header` object are the positions of the values in a line.
 */
class CsvSourcePlugin : KommSourcePlugin {

    override fun getSource(call: IrCall, context: IrPluginContext): MapperSource? {
        if (call.symbol.owner.name.asString() != "csvMapper") {
            return null
        }
        val header = call.typeArguments[0]?.classOrNull?.owner?.takeIf { it.isObject }
            ?: throw MapperSourceException("The header of a csv mapper has to be an object.")
        val lineType = (call.type as IrSimpleType).arguments.first().typeOrNull!!
        val get = lineType.classOrNull!!.owner.functions.single { it.name.asString() == "get" }
        val positions = header.properties.mapNotNull { property ->
            property.getter?.takeIf { it.returnType.isInt() }
                ?.let { Value(property.name.asString(), context.irBuiltIns.stringType, get, header, it) }
        }

        return MapperSource(
            header.kotlinFqName.asString(),
            lineType,
            call.typeArguments[1]!!,
            call.typeArguments.getOrNull(2),
            positions.toList(),
            listOf(header)
        )
    }

    /** `line[Header.position]` */
    private class Value(
        name: String,
        type: IrType,
        private val get: IrSimpleFunction,
        private val header: IrClass,
        private val position: IrSimpleFunction
    ) : SourceProperty(name, type) {

        override fun read(builder: IrBuilderWithScope, source: IrExpression): IrExpression = with(builder) {
            irCall(get.symbol, type).apply {
                arguments[0] = source
                arguments[1] = irCall(position.symbol).apply { arguments[0] = irGetObject(header.symbol) }
            }
        }
    }
}
