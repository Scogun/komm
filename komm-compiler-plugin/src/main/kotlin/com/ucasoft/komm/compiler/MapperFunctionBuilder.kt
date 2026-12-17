package com.ucasoft.komm.compiler

import com.ucasoft.komm.compiler.plugins.SourceProperty
import com.ucasoft.komm.logic.Access
import com.ucasoft.komm.logic.CastKind
import com.ucasoft.komm.logic.ClassInfo
import com.ucasoft.komm.logic.MappingPlan
import com.ucasoft.komm.logic.PropertyInfo
import com.ucasoft.komm.logic.ValueSource
import org.jetbrains.kotlin.backend.common.extensions.IrPluginContext
import org.jetbrains.kotlin.backend.common.lower.DeclarationIrBuilder
import org.jetbrains.kotlin.descriptors.DescriptorVisibilities
import org.jetbrains.kotlin.ir.builders.IrBuilderWithScope
import org.jetbrains.kotlin.ir.builders.declarations.addValueParameter
import org.jetbrains.kotlin.ir.builders.declarations.buildFun
import org.jetbrains.kotlin.ir.builders.irBlock
import org.jetbrains.kotlin.ir.builders.irBlockBody
import org.jetbrains.kotlin.ir.builders.irBranch
import org.jetbrains.kotlin.ir.builders.irCall
import org.jetbrains.kotlin.ir.builders.irCallConstructor
import org.jetbrains.kotlin.ir.builders.irElseBranch
import org.jetbrains.kotlin.ir.builders.irEquals
import org.jetbrains.kotlin.ir.builders.irGet
import org.jetbrains.kotlin.ir.builders.irGetObject
import org.jetbrains.kotlin.ir.builders.irIfNull
import org.jetbrains.kotlin.ir.builders.irImplicitCast
import org.jetbrains.kotlin.ir.builders.irNull
import org.jetbrains.kotlin.ir.builders.irReturn
import org.jetbrains.kotlin.ir.builders.irString
import org.jetbrains.kotlin.ir.builders.irTemporary
import org.jetbrains.kotlin.ir.builders.irVararg
import org.jetbrains.kotlin.ir.builders.irWhen
import org.jetbrains.kotlin.ir.declarations.IrConstructor
import org.jetbrains.kotlin.ir.declarations.IrDeclarationOrigin
import org.jetbrains.kotlin.ir.declarations.IrDeclarationParent
import org.jetbrains.kotlin.ir.declarations.IrSimpleFunction
import org.jetbrains.kotlin.ir.declarations.IrValueParameter
import org.jetbrains.kotlin.ir.declarations.IrVariable
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrStatementOrigin
import org.jetbrains.kotlin.ir.expressions.impl.IrFunctionExpressionImpl
import org.jetbrains.kotlin.ir.expressions.impl.IrGetEnumValueImpl
import org.jetbrains.kotlin.ir.symbols.IrSimpleFunctionSymbol
import org.jetbrains.kotlin.ir.types.IrSimpleType
import org.jetbrains.kotlin.ir.types.IrType
import org.jetbrains.kotlin.ir.types.classOrNull
import org.jetbrains.kotlin.ir.types.makeNotNull
import org.jetbrains.kotlin.ir.types.makeNullable
import org.jetbrains.kotlin.ir.types.typeOrNull
import org.jetbrains.kotlin.ir.types.typeWith
import org.jetbrains.kotlin.ir.util.functions
import org.jetbrains.kotlin.ir.util.patchDeclarationParents
import org.jetbrains.kotlin.ir.util.render
import org.jetbrains.kotlin.name.SpecialNames

/**
 * Renders a plan as the lambda `{ source, context -> Destination(...) }` which replaces a `mapper { }` call.
 *
 * The values of the rules are not inlined: they are moved into the lambda and invoked there.
 */
internal class MapperFunctionBuilder(
    private val context: IrPluginContext,
    private val classes: IrClasses,
    private val conversions: Conversions,
    private val rules: MapperRules,
    private val call: IrCall,
    private val sourceType: IrType,
    private val destinationType: IrType,
    private val contextType: IrType?
) {

    private val functions = mutableMapOf<ValueSource.Cast, IrSimpleFunctionSymbol>()

    /** The functions of `use(...)` which the mapper calls. They are known after [prepare]. */
    val usedFunctions = linkedSetOf<UsedFunction>()

    /** The variables of the lambda which keep the functions of `use(...)`. */
    private val usedVariables = mutableMapOf<UsedFunction, IrVariable>()

    private lateinit var function: IrSimpleFunction
    private lateinit var sourceParameter: IrValueParameter
    private var contextParameter: IrValueParameter? = null

    /** Finds everything the lambda needs before any IR is changed. Returns the problems by slot. */
    fun prepare(plan: MappingPlan, destination: ClassInfo): List<Pair<PropertyInfo, String>> {
        val problems = mutableListOf<Pair<PropertyInfo, String>>()
        for (slot in plan.slots) {
            val value = slot.source
            if (value == ValueSource.Unresolved) {
                continue
            }
            val slotType = with(classes) { slot.slot.type.irType }
            val handle = (value as? ValueSource.Explicit)?.handle ?: (value as? ValueSource.NullSubstitute)?.handle
            if (!fits(handle as IrExpression?, slotType)) {
                problems.add(slot.slot to "The value of the rule does not fit '${slot.slot.name}' (${slotType.render()}).")
            }
            val cast = value as? ValueSource.Cast ?: (value as? ValueSource.NullSubstitute)?.inner as? ValueSource.Cast
            val options = getCastOptions(slot.slot)
            val conversion = (cast?.kind as? CastKind.Plugin)?.handle as Conversion?
            usedFunctions.addAll(conversion?.functions.orEmpty())
            val splitsOrJoins = conversion is Conversion.Join || conversion == Conversion.Split ||
                    (conversion as? Conversion.Chain)?.steps?.first() == Conversion.Split
            if (options?.unknown != null && conversion !is Conversion.EnumByName) {
                problems.add(slot.slot to "ifUnknown can not be used for '${slot.slot.name}': it is not an enum which is mapped from another enum.")
            }
            if (options?.delimiter != null && !splitsOrJoins) {
                problems.add(
                    slot.slot to "delimiter can not be used for '${slot.slot.name}': " +
                            "it is not a string which is mapped from a collection, or a collection which is mapped from a string."
                )
            }
            if (cast == null) {
                continue
            }

            val receiverType = with(classes) { cast.inner.ref.property.type.irType }.makeNotNull()
            val doesNotFit = "'${cast.inner.ref}' (${receiverType.render()}) does not fit '${slot.slot.name}' (${slotType.render()})"
            val addRule = "Add a rule: ${destination.simpleName}::${slot.slot.name} from { ... }."
            val kind = cast.kind
            when {
                kind is CastKind.Function -> {
                    val expectedType = if (kind.safeCall || value is ValueSource.NullSubstitute) slotType.makeNullable() else slotType
                    val function = conversions.findFunction(receiverType, kind.name, kind.packageName, expectedType)
                    if (function == null) {
                        problems.add(slot.slot to "$doesNotFit and there is no ${kind.name}() to convert it. $addRule")
                    } else {
                        functions[cast] = function
                    }
                }
                conversion is Conversion.Failed -> problems.add(slot.slot to "$doesNotFit: ${conversion.problem}. $addRule")
                conversion is Conversion.EnumByName -> when {
                    options?.unknown == null && conversion.unknown.isNotEmpty() -> problems.add(
                        slot.slot to "${conversions.describeUnknown(conversion)}. Add ifUnknown { ... } to the rule of '${slot.slot.name}'."
                    )
                    !fits(options?.unknown, slotType) ->
                        problems.add(slot.slot to "The value of ifUnknown does not fit '${slot.slot.name}' (${slotType.render()}).")
                }
            }
        }
        return problems
    }

    private fun getCastOptions(slot: PropertyInfo) = rules.overrides[slot.name]?.castOptions as CastOptions?

    /**
     * Whether a property of the [expectedType] can take the value which a rule gives. The compiler does not check that:
     * the type of a property reference is covariant, so `T` of a rule becomes a common supertype of both types.
     */
    private fun fits(handle: IrExpression?, expectedType: IrType): Boolean {
        val valueType = (handle?.type as? IrSimpleType)?.arguments?.lastOrNull()?.typeOrNull ?: return true
        return classes.isSubtype(valueType, expectedType)
    }

    fun build(plan: MappingPlan, destination: ClassInfo, parent: IrDeclarationParent): IrExpression {
        function = context.irFactory.buildFun {
            startOffset = call.startOffset
            endOffset = call.endOffset
            name = SpecialNames.ANONYMOUS
            origin = IrDeclarationOrigin.LOCAL_FUNCTION_FOR_LAMBDA
            visibility = DescriptorVisibilities.LOCAL
            returnType = destinationType
        }
        function.parent = parent
        sourceParameter = function.addValueParameter("source", sourceType)
        contextParameter = contextType?.let { function.addValueParameter("context", it) }

        val constructor = destination.handle as IrConstructor
        val (constructorSlots, bodySlots) = plan.slots
            .filter { it.source != ValueSource.Skip }
            .partition { it.slot.isCtorParam }
        function.body = DeclarationIrBuilder(context, function.symbol, call.startOffset, call.endOffset).irBlockBody {
            // A function is taken once, and when the mapper is called: another mapper can be declared after this one.
            usedFunctions.forEach { usedVariables[it] = irTemporary(it.handle.patchDeclarationParents(function), "use") }
            val constructorCall = irCallConstructor(
                constructor.symbol,
                (destinationType as? IrSimpleType)?.arguments.orEmpty().mapNotNull { it.typeOrNull }
            )
            constructorSlots.forEach {
                constructorCall.arguments[(it.slot.handle as IrValueParameter).indexInParameters] = getValue(it.slot, it.source)
            }
            if (bodySlots.isEmpty()) {
                +irReturn(constructorCall)
            } else {
                val result = irTemporary(constructorCall, "result")
                bodySlots.forEach {
                    +irCall((it.slot.handle as IrSimpleFunction).symbol).apply {
                        arguments[0] = irGet(result)
                        arguments[1] = getValue(it.slot, it.source)
                    }
                }
                +irReturn(irGet(result))
            }
        }

        return IrFunctionExpressionImpl(call.startOffset, call.endOffset, call.type, function, IrStatementOrigin.LAMBDA)
    }

    private fun IrBuilderWithScope.getValue(slot: PropertyInfo, value: ValueSource): IrExpression = when (value) {
        is ValueSource.Direct -> read(value)
        is ValueSource.Cast -> convert(slot, value)
        is ValueSource.Explicit -> invoke(value.handle as IrExpression)
        is ValueSource.NullSubstitute -> irBlock {
            val inner = irTemporary(getValue(slot, value.inner))
            +irIfNull(with(classes) { slot.type.irType }, irGet(inner), invoke(value.handle as IrExpression), irGet(inner))
        }
        else -> error("There is nothing to render for ${slot.name}")
    }

    private fun IrBuilderWithScope.read(direct: ValueSource.Direct): IrExpression {
        val property = direct.ref.property
        val embedded = direct.ref.embedded ?: return assertNotNull(get(irGet(sourceParameter), property), direct)
        val embeddedValue = get(irGet(sourceParameter), embedded)
        if (!embedded.type.nullable) {
            return assertNotNull(get(embeddedValue, property), direct)
        }

        return when (direct.access) {
            Access.Safe -> safeCall(embeddedValue) { get(it, property) }
            Access.AssertNotNull -> assertNotNull(get(checkNotNull(embeddedValue), property), direct)
            Access.Plain -> get(embeddedValue, property)
        }
    }

    private fun IrBuilderWithScope.get(receiver: IrExpression, property: PropertyInfo) =
        when (val handle = property.handle) {
            is SourceProperty -> handle.read(this, receiver)
            else -> irCall((handle as IrSimpleFunction).symbol, with(classes) { property.type.irType }).apply {
                arguments[0] = receiver
            }
        }

    private fun IrBuilderWithScope.assertNotNull(value: IrExpression, direct: ValueSource.Direct) =
        if (direct.access == Access.AssertNotNull && direct.ref.property.type.nullable) checkNotNull(value) else value

    private fun IrBuilderWithScope.checkNotNull(value: IrExpression): IrExpression {
        val type = value.type.makeNotNull()
        return irCall(context.irBuiltIns.checkNotNullSymbol, type).apply {
            typeArguments[0] = type
            arguments[0] = value
        }
    }

    /** `value?.let(body)` */
    private fun IrBuilderWithScope.safeCall(value: IrExpression, body: (IrExpression) -> IrExpression) = irBlock {
        val receiver = irTemporary(value)
        val result = body(irImplicitCast(irGet(receiver), receiver.type.makeNotNull()))
        +irIfNull(result.type.makeNullable(), irGet(receiver), irNull(), result)
    }

    private fun IrBuilderWithScope.convert(slot: PropertyInfo, cast: ValueSource.Cast): IrExpression =
        when (val kind = cast.kind) {
            is CastKind.Function -> {
                val function = functions.getValue(cast)
                val value = read(cast.inner)
                if (kind.safeCall) {
                    safeCall(value) { irCall(function).apply { arguments[0] = it } }
                } else {
                    irCall(function).apply { arguments[0] = value }
                }
            }
            is CastKind.Plugin -> {
                val conversion = kind.handle as Conversion
                val options = getCastOptions(slot)
                val value = read(ValueSource.Direct(cast.inner.ref, kind.access))
                if (kind.safeCall) {
                    safeCall(value) { convert(conversion, it, slot, options) }
                } else {
                    convert(conversion, value, slot, options)
                }
            }
        }

    /** Applies the [conversion] to the not null [value]. The [options] are the ones of the [slot], so an element gets none. */
    private fun IrBuilderWithScope.convert(
        conversion: Conversion,
        value: IrExpression,
        slot: PropertyInfo?,
        options: CastOptions?
    ): IrExpression = when (conversion) {
        Conversion.Identity -> value
        is Conversion.Call -> irCall(conversion.function, conversion.type).apply {
            conversion.typeArguments.forEachIndexed { index, type -> typeArguments[index] = type }
            arguments[0] = value
        }
        is Conversion.Use -> {
            val used = conversion.function
            irCall(used.invoke, used.returnType).apply {
                val values = listOf(value, getContext())
                arguments[0] = irGet(usedVariables.getValue(used))
                arguments[1] = if (used.contextFirst) values[1] else values[0]
                if (used.contextType != null) {
                    arguments[2] = if (used.contextFirst) values[0] else values[1]
                }
            }
        }
        is Conversion.Chain -> conversion.steps.fold(value) { result, step -> convert(step, result, slot, options) }
        is Conversion.Each -> irCall(conversions.map, context.irBuiltIns.listClass.typeWith(conversion.resultElementType)).apply {
            typeArguments[0] = conversion.elementType
            typeArguments[1] = conversion.resultElementType
            arguments[0] = value
            arguments[1] = lambda(conversion.elementType, conversion.resultElementType) {
                convert(conversion.element, irGet(it), null, null)
            }
        }
        is Conversion.Nullable ->
            if (conversion.assert) {
                convert(conversion.inner, checkNotNull(value), null, null)
            } else {
                safeCall(value) { convert(conversion.inner, it, null, null) }
            }
        is Conversion.EnumByName -> irBlock {
            val constant = irTemporary(value)
            val unknown = options?.unknown
            val branches = conversion.entries.map { (from, to) ->
                irBranch(
                    irEquals(irGet(constant), IrGetEnumValueImpl(startOffset, endOffset, conversion.sourceType, from.symbol)),
                    IrGetEnumValueImpl(startOffset, endOffset, conversion.type, to.symbol)
                )
            }
            val otherwise = if (unknown == null) irCall(context.irBuiltIns.noWhenBranchMatchedExceptionSymbol) else invoke(unknown)
            val type = if (unknown == null || slot == null) conversion.type else with(classes) { slot.type.irType }
            +irWhen(type, branches + irElseBranch(otherwise))
        }
        is Conversion.Join -> irCall(conversions.joinToString).apply {
            typeArguments[0] = conversion.elementType
            arguments[0] = value
            arguments[1] = getDelimiter(options)
        }
        Conversion.Split -> irCall(conversions.split).apply {
            arguments[0] = value
            arguments[1] = irVararg(context.irBuiltIns.stringType, listOf(getDelimiter(options)))
        }
        is Conversion.Failed -> error("There is nothing to render: ${conversion.problem}")
    }

    private fun IrBuilderWithScope.getDelimiter(options: CastOptions?) =
        options?.delimiter?.patchDeclarationParents(function) ?: irString(DEFAULT_DELIMITER)

    /** `{ it -> body(it) }` */
    private fun IrBuilderWithScope.lambda(
        parameterType: IrType,
        returnType: IrType,
        body: IrBuilderWithScope.(IrValueParameter) -> IrExpression
    ): IrExpression {
        val lambda = context.irFactory.buildFun {
            startOffset = this@lambda.startOffset
            endOffset = this@lambda.endOffset
            name = SpecialNames.ANONYMOUS
            origin = IrDeclarationOrigin.LOCAL_FUNCTION_FOR_LAMBDA
            visibility = DescriptorVisibilities.LOCAL
            this.returnType = returnType
        }
        lambda.parent = scope.getLocalDeclarationParent()
        val parameter = lambda.addValueParameter("it", parameterType)
        lambda.body = DeclarationIrBuilder(context, lambda.symbol, startOffset, endOffset).irBlockBody {
            +irReturn(body(parameter))
        }

        return IrFunctionExpressionImpl(
            startOffset,
            endOffset,
            context.irBuiltIns.functionN(1).typeWith(parameterType, returnType),
            lambda,
            IrStatementOrigin.LAMBDA
        )
    }

    /** `handle.invoke(context, source)`: the handle is a value of the function type `C.(S) -> T`. */
    private fun IrBuilderWithScope.invoke(handle: IrExpression): IrExpression {
        val type = handle.type as IrSimpleType
        val invoke = type.classOrNull!!.owner.functions.first { it.name.asString() == "invoke" }
        return irCall(invoke.symbol, type.arguments.last().typeOrNull ?: context.irBuiltIns.anyNType).apply {
            arguments[0] = handle.patchDeclarationParents(function)
            arguments[1] = getContext()
            arguments[2] = irGet(sourceParameter)
        }
    }

    private fun IrBuilderWithScope.getContext() =
        contextParameter?.let { irGet(it) } ?: irGetObject(context.irBuiltIns.unitClass)

    private companion object {
        const val DEFAULT_DELIMITER = ", "
    }
}
