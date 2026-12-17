package com.ucasoft.komm.compiler.exposed

import com.ucasoft.komm.compiler.plugins.KommSourcePlugin
import com.ucasoft.komm.compiler.plugins.MapperSource
import com.ucasoft.komm.compiler.plugins.MapperSourceException
import com.ucasoft.komm.compiler.plugins.SourceProperty
import org.jetbrains.kotlin.backend.common.extensions.IrPluginContext
import org.jetbrains.kotlin.descriptors.DescriptorVisibilities
import org.jetbrains.kotlin.ir.builders.IrBuilderWithScope
import org.jetbrains.kotlin.ir.builders.irCall
import org.jetbrains.kotlin.ir.builders.irGetObject
import org.jetbrains.kotlin.ir.declarations.IrClass
import org.jetbrains.kotlin.ir.declarations.IrParameterKind
import org.jetbrains.kotlin.ir.declarations.IrProperty
import org.jetbrains.kotlin.ir.declarations.IrSimpleFunction
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.types.IrSimpleType
import org.jetbrains.kotlin.ir.types.IrType
import org.jetbrains.kotlin.ir.types.classFqName
import org.jetbrains.kotlin.ir.types.classOrNull
import org.jetbrains.kotlin.ir.types.isMarkedNullable
import org.jetbrains.kotlin.ir.types.typeOrNull
import org.jetbrains.kotlin.ir.util.functions
import org.jetbrains.kotlin.ir.util.getPackageFragment
import org.jetbrains.kotlin.ir.util.isObject
import org.jetbrains.kotlin.ir.util.kotlinFqName
import org.jetbrains.kotlin.ir.util.parentClassOrNull
import org.jetbrains.kotlin.ir.util.properties

/**
 * Maps a row of an Exposed table: `rowMapper<Users, User> { }` of `komm-dsl-exposed`.
 *
 * The columns of the table object are the properties of the source: a property `Column<T>` is a value of the type `T`,
 * which is read from the row as `row[Users.column]`.
 */
class ExposedSourcePlugin : KommSourcePlugin {

    override fun getSource(call: IrCall, context: IrPluginContext): MapperSource? {
        val function = call.symbol.owner
        val isRowMapper = function.name.asString() == ROW_MAPPER && function.parentClassOrNull == null &&
                function.getPackageFragment().packageFqName.asString() == DSL_PACKAGE
        if (!isRowMapper) {
            return null
        }

        val table = call.typeArguments[0]?.classOrNull?.owner?.takeIf { it.isObject }
            ?: throw MapperSourceException("The table of a row mapper has to be an object.")
        // The mapping function is (ResultRow) -> D or (ResultRow, C) -> D.
        val rowType = (call.type as IrSimpleType).arguments.first().typeOrNull!!
        val get = rowType.classOrNull!!.owner.functions.first {
            it.name.asString() == "get" && it.typeParameters.size == 1 &&
                    it.parameters.count { parameter -> parameter.kind == IrParameterKind.Regular } == 1
        }

        return MapperSource(
            table.kotlinFqName.asString(),
            rowType,
            call.typeArguments[1]!!,
            call.typeArguments.getOrNull(2),
            table.properties.mapNotNull { getColumn(it, table, get) }.toList(),
            listOf(table)
        )
    }

    private fun getColumn(property: IrProperty, table: IrClass, get: IrSimpleFunction): SourceProperty? {
        val getter = property.getter?.takeIf { it.visibility == DescriptorVisibilities.PUBLIC } ?: return null
        val type = getter.returnType as? IrSimpleType ?: return null
        if (type.classFqName?.asString() != COLUMN || type.isMarkedNullable()) {
            return null
        }
        val valueType = type.arguments.singleOrNull()?.typeOrNull ?: return null

        return Column(property.name.asString(), valueType, table, getter, get)
    }

    /** `row[Table.column]` */
    private class Column(
        name: String,
        type: IrType,
        private val table: IrClass,
        private val getter: IrSimpleFunction,
        private val get: IrSimpleFunction
    ) : SourceProperty(name, type) {

        override fun read(builder: IrBuilderWithScope, source: IrExpression): IrExpression = with(builder) {
            irCall(get.symbol, type).apply {
                typeArguments[0] = type
                arguments[0] = source
                arguments[1] = irCall(getter.symbol).apply { arguments[0] = irGetObject(table.symbol) }
            }
        }
    }

    private companion object {
        const val DSL_PACKAGE = "com.ucasoft.komm.dsl.exposed"
        const val ROW_MAPPER = "rowMapper"
        const val COLUMN = "org.jetbrains.exposed.v1.core.Column"
    }
}
