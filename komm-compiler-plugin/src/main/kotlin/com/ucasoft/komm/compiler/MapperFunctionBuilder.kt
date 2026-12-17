package com.ucasoft.komm.compiler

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
import org.jetbrains.kotlin.ir.builders.irCall
import org.jetbrains.kotlin.ir.builders.irCallConstructor
import org.jetbrains.kotlin.ir.builders.irGet
import org.jetbrains.kotlin.ir.builders.irGetObject
import org.jetbrains.kotlin.ir.builders.irIfNull
import org.jetbrains.kotlin.ir.builders.irImplicitCast
import org.jetbrains.kotlin.ir.builders.irNull
import org.jetbrains.kotlin.ir.builders.irReturn
import org.jetbrains.kotlin.ir.builders.irTemporary
import org.jetbrains.kotlin.ir.declarations.IrConstructor
import org.jetbrains.kotlin.ir.declarations.IrDeclarationOrigin
import org.jetbrains.kotlin.ir.declarations.IrDeclarationParent
import org.jetbrains.kotlin.ir.declarations.IrFile
import org.jetbrains.kotlin.ir.declarations.IrParameterKind
import org.jetbrains.kotlin.ir.declarations.IrSimpleFunction
import org.jetbrains.kotlin.ir.declarations.IrValueParameter
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrStatementOrigin
import org.jetbrains.kotlin.ir.expressions.impl.IrFunctionExpressionImpl
import org.jetbrains.kotlin.ir.symbols.IrSimpleFunctionSymbol
import org.jetbrains.kotlin.ir.types.IrSimpleType
import org.jetbrains.kotlin.ir.types.IrType
import org.jetbrains.kotlin.ir.types.classOrNull
import org.jetbrains.kotlin.ir.types.makeNotNull
import org.jetbrains.kotlin.ir.types.makeNullable
import org.jetbrains.kotlin.ir.types.typeOrNull
import org.jetbrains.kotlin.ir.util.functions
import org.jetbrains.kotlin.ir.util.patchDeclarationParents
import org.jetbrains.kotlin.ir.util.render
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.SpecialNames

/**
 * Renders a plan as the lambda `{ source, context -> Destination(...) }` which replaces a `mapper { }` call.
 *
 * The values of the rules are not inlined: they are moved into the lambda and invoked there.
 */
internal class MapperFunctionBuilder(
    private val context: IrPluginContext,
    private val classes: IrClasses,
    private val file: IrFile,
    private val call: IrCall,
    private val sourceType: IrType,
    private val destinationType: IrType,
    private val contextType: IrType?
) {

    private val conversions = mutableMapOf<ValueSource.Cast, IrSimpleFunctionSymbol>()

    private lateinit var function: IrSimpleFunction
    private lateinit var sourceParameter: IrValueParameter
    private var contextParameter: IrValueParameter? = null

    /** Finds everything the lambda needs before any IR is changed. Returns the problems by slot. */
    fun prepare(plan: MappingPlan, destination: ClassInfo): List<Pair<PropertyInfo, String>> {
        val problems = mutableListOf<Pair<PropertyInfo, String>>()
        for (slot in plan.slots) {
            val value = slot.source
            val slotType = with(classes) { slot.slot.type.irType }
            val handle = (value as? ValueSource.Explicit)?.handle ?: (value as? ValueSource.NullSubstitute)?.handle
            if (!fits(handle as IrExpression?, slotType)) {
                problems.add(slot.slot to "The value of the rule does not fit '${slot.slot.name}' (${slotType.render()}).")
            }
            val cast = value as? ValueSource.Cast ?: (value as? ValueSource.NullSubstitute)?.inner as? ValueSource.Cast
            val kind = cast?.kind as? CastKind.Function ?: continue
            val receiverType = with(classes) { cast.inner.ref.property.type.irType }.makeNotNull()
            val expectedType = if (kind.safeCall || value is ValueSource.NullSubstitute) slotType.makeNullable() else slotType
            val conversion = findConversion(receiverType, kind, expectedType)
            if (conversion == null) {
                problems.add(
                    slot.slot to "'${cast.inner.ref}' (${receiverType.render()}) does not fit '${slot.slot.name}' (${slotType.render()}) " +
                            "and there is no ${kind.name}() to convert it. Add a rule: ${destination.simpleName}::${slot.slot.name} from { ... }."
                )
            } else {
                conversions[cast] = conversion
            }
        }
        return problems
    }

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
        is ValueSource.Cast -> convert(value)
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
        irCall((property.handle as IrSimpleFunction).symbol, with(classes) { property.type.irType }).apply {
            arguments[0] = receiver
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

    private fun IrBuilderWithScope.convert(cast: ValueSource.Cast): IrExpression {
        val conversion = conversions.getValue(cast)
        val value = read(cast.inner)
        return if ((cast.kind as CastKind.Function).safeCall) {
            safeCall(value) { irCall(conversion).apply { arguments[0] = it } }
        } else {
            irCall(conversion).apply { arguments[0] = value }
        }
    }

    /** `handle.invoke(context, source)`: the handle is a value of the function type `C.(S) -> T`. */
    private fun IrBuilderWithScope.invoke(handle: IrExpression): IrExpression {
        val type = handle.type as IrSimpleType
        val invoke = type.classOrNull!!.owner.functions.first { it.name.asString() == "invoke" }
        return irCall(invoke.symbol, type.arguments.last().typeOrNull ?: context.irBuiltIns.anyNType).apply {
            arguments[0] = handle.patchDeclarationParents(function)
            arguments[1] = contextParameter?.let { irGet(it) } ?: irGetObject(context.irBuiltIns.unitClass)
            arguments[2] = irGet(sourceParameter)
        }
    }

    /** A member `name()` of the type, or an extension `Type.name()` of the standard library, which returns [expectedType]. */
    private fun findConversion(receiverType: IrType, kind: CastKind.Function, expectedType: IrType): IrSimpleFunctionSymbol? {
        val members = receiverType.classOrNull?.owner?.functions.orEmpty()
            .filter { it.name.asString() == kind.name && it.parameters.all { parameter -> parameter.kind == IrParameterKind.DispatchReceiver } }
        val finder = context.finderForSource(file)
        val extensions = (kind.packageName?.let(::listOf) ?: CONVERSION_PACKAGES).asSequence()
            .flatMap { finder.findFunctions(CallableId(FqName(it), Name.identifier(kind.name))) }
            .map { it.owner }
            .filter {
                val receiver = it.parameters.singleOrNull()
                receiver != null && receiver.kind == IrParameterKind.ExtensionReceiver &&
                        classes.isSubtype(receiverType, receiver.type)
            }

        return (members + extensions)
            .firstOrNull {
                it.typeParameters.isEmpty() && it.visibility == DescriptorVisibilities.PUBLIC &&
                        classes.isSubtype(it.returnType, expectedType)
            }
            ?.symbol
    }

    private companion object {
        val CONVERSION_PACKAGES = listOf("kotlin", "kotlin.text", "kotlin.collections")
    }
}
