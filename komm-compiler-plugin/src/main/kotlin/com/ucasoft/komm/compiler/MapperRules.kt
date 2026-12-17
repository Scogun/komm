package com.ucasoft.komm.compiler

import com.ucasoft.komm.logic.Override
import org.jetbrains.kotlin.ir.IrElement
import org.jetbrains.kotlin.ir.IrStatement
import org.jetbrains.kotlin.ir.declarations.IrFunction
import org.jetbrains.kotlin.ir.declarations.IrParameterKind
import org.jetbrains.kotlin.ir.declarations.IrSimpleFunction
import org.jetbrains.kotlin.ir.declarations.IrValueParameter
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrFunctionExpression
import org.jetbrains.kotlin.ir.expressions.IrGetObjectValue
import org.jetbrains.kotlin.ir.expressions.IrGetValue
import org.jetbrains.kotlin.ir.expressions.IrPropertyReference
import org.jetbrains.kotlin.ir.expressions.IrReturn
import org.jetbrains.kotlin.ir.expressions.IrTypeOperator
import org.jetbrains.kotlin.ir.expressions.IrTypeOperatorCall
import org.jetbrains.kotlin.ir.expressions.IrVararg
import org.jetbrains.kotlin.ir.util.getPackageFragment
import org.jetbrains.kotlin.ir.util.parentClassOrNull
import org.jetbrains.kotlin.ir.util.statements
import org.jetbrains.kotlin.ir.visitors.IrVisitorVoid
import org.jetbrains.kotlin.ir.visitors.acceptChildrenVoid
import org.jetbrains.kotlin.ir.visitors.acceptVoid

internal const val DSL_PACKAGE = "com.ucasoft.komm.dsl"

internal const val MAPPER = "mapper"

private const val BUILDER = "MapperBuilder"

internal fun IrFunction.isMapperFunction() =
    name.asString() == MAPPER && parentClassOrNull == null && getPackageFragment().packageFqName.asString() == DSL_PACKAGE

private fun IrFunction.isBuilderFunction() =
    parentClassOrNull?.name?.asString() == BUILDER && getPackageFragment().packageFqName.asString() == DSL_PACKAGE

internal fun IrCall.getArgument(name: String) =
    symbol.owner.parameters.firstOrNull { it.name.asString() == name }?.let { arguments[it.indexInParameters] }

private fun IrCall.getArgument(kind: IrParameterKind) =
    symbol.owner.parameters.firstOrNull { it.kind == kind }?.let { arguments[it.indexInParameters] }

/**
 * The rules written inside `mapper { }`.
 *
 * A handle of an [Override] is the expression given to `from` or `ifNull`: a value of the function type `C.(S) -> T`.
 */
internal class MapperRules(
    val overrides: Map<String, Override> = emptyMap(),
    val embedded: List<String> = emptyList(),
    /** The rule of a destination property, to report problems at its line. */
    val elements: Map<String, IrElement> = emptyMap()
)

internal class MapperRulesReader(private val reporter: Reporter) {

    private val overrides = linkedMapOf<String, Override>()
    private val embedded = mutableListOf<String>()
    private val elements = mutableMapOf<String, IrElement>()

    fun read(block: IrFunctionExpression): MapperRules {
        block.function.body?.statements?.forEach { read(it.unwrap(), block.function) }
        return MapperRules(overrides, embedded, elements)
    }

    private fun read(statement: IrStatement, block: IrSimpleFunction) {
        if (statement is IrGetObjectValue) {
            return
        }
        val call = (statement as? IrCall)?.takeIf { it.symbol.owner.isBuilderFunction() }
        if (call == null) {
            reporter.error(statement, "Only mapping rules (from, ifNull, embedded, ignore) are allowed inside mapper { }.")
            return
        }

        val receiver = call.getArgument(IrParameterKind.ExtensionReceiver)
        val value = call.getArgument(IrParameterKind.Regular)
        when (call.symbol.owner.name.asString()) {
            "from" -> {
                val name = getPropertyName(receiver) ?: return
                if (value is IrPropertyReference) {
                    add(name, call, Override(sourceName = value.symbol.owner.name.asString()))
                } else {
                    add(name, call, Override(explicit = getHandle(value, block) ?: return))
                }
            }
            "ifNull" -> {
                val handle = getHandle(value, block) ?: return
                val source = (receiver as? IrCall)?.takeIf { it.symbol.owner.isBuilderFunction() }
                if (source == null) {
                    add(getPropertyName(receiver) ?: return, call, Override(nullSubstitute = handle))
                } else {
                    val name = getPropertyName(source.getArgument(IrParameterKind.ExtensionReceiver)) ?: return
                    val sourceName = getPropertyName(source.getArgument(IrParameterKind.Regular)) ?: return
                    add(name, call, Override(sourceName = sourceName, nullSubstitute = handle))
                }
            }
            "embedded" -> getPropertyNames(value).forEach {
                if (it in embedded) {
                    reporter.error(call, "'$it' is embedded more than once.")
                } else {
                    embedded.add(it)
                }
            }
            "ignore" -> getPropertyNames(value).forEach { add(it, call, Override(ignore = true)) }
            else -> reporter.error(call, "'${call.symbol.owner.name}' is not supported by this version of the KOMM compiler plugin.")
        }
    }

    private fun add(name: String, element: IrElement, rule: Override) {
        if (overrides.containsKey(name)) {
            reporter.error(element, "There is more than one rule for '$name'.")
            return
        }
        overrides[name] = rule
        elements[name] = element
    }

    private fun getPropertyNames(argument: IrExpression?) =
        (argument as? IrVararg)?.elements.orEmpty().mapNotNull { getPropertyName(it) }

    private fun getPropertyName(element: IrElement?): String? {
        if (element is IrPropertyReference) {
            return element.symbol.owner.name.asString()
        }
        if (element != null) {
            reporter.error(element, "A property reference like Type::property is expected here.")
        }
        return null
    }

    /** The value can be any expression, but it is evaluated outside the block, so it can not use the builder. */
    private fun getHandle(value: IrExpression?, block: IrSimpleFunction): IrExpression? {
        if (value == null) {
            return null
        }
        var usesBuilder = false
        value.acceptVoid(object : IrVisitorVoid() {

            override fun visitElement(element: IrElement) = element.acceptChildrenVoid(this)

            override fun visitGetValue(expression: IrGetValue) {
                if ((expression.symbol.owner as? IrValueParameter)?.parent == block) {
                    usesBuilder = true
                }
            }
        })
        if (usesBuilder) {
            reporter.error(value, "A value of a rule can not use the mapper builder.")
            return null
        }
        return value
    }

    private fun IrStatement.unwrap(): IrStatement = when {
        this is IrReturn -> value.unwrap()
        this is IrTypeOperatorCall && operator == IrTypeOperator.IMPLICIT_COERCION_TO_UNIT -> argument.unwrap()
        else -> this
    }
}
