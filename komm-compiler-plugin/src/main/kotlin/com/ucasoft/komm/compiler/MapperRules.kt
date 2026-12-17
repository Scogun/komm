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
import org.jetbrains.kotlin.ir.symbols.IrClassSymbol
import org.jetbrains.kotlin.ir.types.IrSimpleType
import org.jetbrains.kotlin.ir.types.classOrNull
import org.jetbrains.kotlin.ir.types.typeOrNull
import org.jetbrains.kotlin.ir.util.getPackageFragment
import org.jetbrains.kotlin.ir.util.parentClassOrNull
import org.jetbrains.kotlin.ir.util.statements
import org.jetbrains.kotlin.ir.visitors.IrVisitorVoid
import org.jetbrains.kotlin.ir.visitors.acceptChildrenVoid
import org.jetbrains.kotlin.ir.visitors.acceptVoid

internal const val DSL_PACKAGE = "com.ucasoft.komm.dsl"

internal const val MAPPER = "mapper"

private const val BUILDER = "RulesBuilder"

private val PROPERTY_RULES = setOf("from", "ifNull", "ifUnknown", "delimiter")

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
 * Its cast options are [CastOptions].
 */
internal class MapperRules(
    val overrides: Map<String, Override> = emptyMap(),
    val embedded: List<String> = emptyList(),
    /** The functions given to `use(...)`: values of function types. */
    val used: List<IrExpression> = emptyList(),
    /** The rule of a destination property, to report problems at its line. */
    val elements: Map<String, IrElement> = emptyMap()
)

internal class MapperRulesReader(private val reporter: Reporter) {

    private val overrides = linkedMapOf<String, Override>()
    private val embedded = mutableListOf<String>()
    private val used = mutableListOf<IrExpression>()
    private val elements = mutableMapOf<String, IrElement>()

    fun read(block: IrFunctionExpression): MapperRules {
        block.function.body?.statements?.forEach { read(it.unwrap(), block.function) }
        return MapperRules(overrides, embedded, used, elements)
    }

    private fun read(statement: IrStatement, block: IrSimpleFunction) {
        if (statement is IrGetObjectValue) {
            return
        }
        val call = (statement as? IrCall)?.takeIf { it.symbol.owner.isBuilderFunction() }
        if (call == null) {
            reporter.error(statement, "Only mapping rules (from, ifNull, ifUnknown, delimiter, embedded, use, ignore) are allowed inside mapper { }.")
            return
        }

        val value = call.getArgument(IrParameterKind.Regular)
        when (call.symbol.owner.name.asString()) {
            in PROPERTY_RULES -> {
                val rule = PropertyRule()
                if (rule.read(call, block)) {
                    add(rule.name, call, rule.toOverride())
                }
            }
            "embedded" -> getPropertyNames(value).forEach {
                if (it in embedded) {
                    reporter.error(call, "'$it' is embedded more than once.")
                } else {
                    embedded.add(it)
                }
            }
            "use" -> (value as? IrVararg)?.elements.orEmpty().forEach {
                if (it is IrExpression) {
                    getHandle(it, block)?.let(used::add)
                } else {
                    reporter.error(it, "The functions of use(...) have to be given one by one, without *.")
                }
            }
            "ignore" -> getPropertyNames(value).forEach { add(it, call, Override(ignore = true)) }
            else -> reporter.error(call, "'${call.symbol.owner.name}' is not supported by this version of the KOMM compiler plugin.")
        }
    }

    /**
     * The rules of one property, which follow each other:
     * `Destination::property from Source::property ifNull { ... } ifUnknown { ... } delimiter "..."`.
     */
    private inner class PropertyRule {

        lateinit var name: String
        private val values = mutableMapOf<String, IrExpression>()
        private var sourceName: String? = null

        /** Reads the rule before the [call] first, as the [call] is applied to its result. */
        fun read(call: IrCall, block: IrSimpleFunction): Boolean {
            val function = call.symbol.owner.name.asString()
            val receiver = call.getArgument(IrParameterKind.ExtensionReceiver)
            val value = call.getArgument(IrParameterKind.Regular)
            val previous = (receiver as? IrCall)?.takeIf { it.symbol.owner.isBuilderFunction() }
            when {
                previous != null && previous.symbol.owner.name.asString() in PROPERTY_RULES ->
                    if (!read(previous, block)) return false
                else -> name = getPropertyName(receiver) ?: return false
            }
            if (function == "from" && value is IrPropertyReference) {
                val receiver = value.dispatchReceiver
                if (receiver != null && (receiver as? IrGetObjectValue)?.symbol != block.getSourceOwner()) {
                    reporter.error(value, "A reference to a property of an instance can not be a source: use Type::property.")
                    return false
                }
                sourceName = value.symbol.owner.name.asString()
                return true
            }
            val handle = getHandle(value, block) ?: return false
            if (values.containsKey(function)) {
                // The first one stays, so the property gets no more errors because of this one.
                reporter.error(call, "There is more than one $function for '$name'.")
            } else {
                values[function] = handle
            }
            return true
        }

        fun toOverride(): Override {
            val unknown = values["ifUnknown"]
            val delimiter = values["delimiter"]
            return Override(
                explicit = values["from"],
                sourceName = sourceName,
                nullSubstitute = values["ifNull"],
                castOptions = if (unknown != null || delimiter != null) CastOptions(unknown, delimiter) else null
            )
        }
    }

    /** `P` of the block `RulesBuilder<P, S, D, C>.() -> Unit`: the class whose properties are the sources. */
    private fun IrSimpleFunction.getSourceOwner(): IrClassSymbol? {
        val builder = parameters.firstOrNull { it.kind == IrParameterKind.ExtensionReceiver }?.type as? IrSimpleType
        return builder?.arguments?.firstOrNull()?.typeOrNull?.classOrNull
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
