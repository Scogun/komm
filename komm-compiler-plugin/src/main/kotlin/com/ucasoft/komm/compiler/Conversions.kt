package com.ucasoft.komm.compiler

import com.ucasoft.komm.logic.DescribedCast
import org.jetbrains.kotlin.backend.common.extensions.IrPluginContext
import org.jetbrains.kotlin.descriptors.DescriptorVisibilities
import org.jetbrains.kotlin.ir.declarations.IrEnumEntry
import org.jetbrains.kotlin.ir.declarations.IrFile
import org.jetbrains.kotlin.ir.declarations.IrParameterKind
import org.jetbrains.kotlin.ir.declarations.IrSimpleFunction
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.symbols.IrSimpleFunctionSymbol
import org.jetbrains.kotlin.ir.types.IrType
import org.jetbrains.kotlin.ir.types.classOrNull
import org.jetbrains.kotlin.ir.types.isString
import org.jetbrains.kotlin.ir.types.makeNotNull
import org.jetbrains.kotlin.ir.types.typeOrNull
import org.jetbrains.kotlin.ir.types.typeWith
import org.jetbrains.kotlin.ir.util.functions
import org.jetbrains.kotlin.ir.util.isEnumClass
import org.jetbrains.kotlin.ir.util.render
import org.jetbrains.kotlin.ir.util.substitute
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name

/** What `ifUnknown` and `delimiter` say about the conversion of a property. */
internal class CastOptions(val unknown: IrExpression? = null, val delimiter: IrExpression? = null)

/**
 * How a not null value is converted into a value of another type.
 * It is the handle of a frontend cast in a mapping plan, so the plan can show it.
 */
internal sealed class Conversion : DescribedCast {

    /** Why the value can not be converted, when it can not. */
    open val problem: String?
        get() = null

    /** The functions of `use(...)` which the conversion calls. */
    open val functions: List<UsedFunction>
        get() = emptyList()

    /** The value fits as it is. */
    object Identity : Conversion() {

        override fun describe(value: String, safeCall: Boolean) = value
    }

    /** `value.function()` */
    class Call(
        val function: IrSimpleFunctionSymbol,
        val type: IrType = function.owner.returnType,
        val typeArguments: List<IrType> = emptyList()
    ) : Conversion() {

        override fun describe(value: String, safeCall: Boolean) = "$value${dot(safeCall)}${function.owner.name}()"
    }

    /** `function(value)`: a function of `use(...)`. */
    class Use(val function: UsedFunction) : Conversion() {

        override val functions = listOf(function)

        override fun describe(value: String, safeCall: Boolean) =
            if (safeCall) "$value?.let { ${function.describe("it")} }" else function.describe(value)
    }

    /** The constant with the same name. [unknown] constants of the source have none. */
    class EnumByName(
        val sourceType: IrType,
        val type: IrType,
        val entries: List<Pair<IrEnumEntry, IrEnumEntry>>,
        val unknown: List<IrEnumEntry>
    ) : Conversion() {

        override fun describe(value: String, safeCall: Boolean): String {
            val name = type.classOrNull?.owner?.name
            return if (safeCall) "$value?.let { $name.valueOf(it.name) }" else "$name.valueOf($value.name)"
        }
    }

    /** `value.map { element(it) }` */
    class Each(val element: Conversion, val elementType: IrType, val resultElementType: IrType) : Conversion() {

        override val functions
            get() = element.functions

        override fun describe(value: String, safeCall: Boolean) =
            "$value${dot(safeCall)}map { ${element.describe("it", false)} }"
    }

    /** `value.joinToString(delimiter)` */
    class Join(val elementType: IrType) : Conversion() {

        override fun describe(value: String, safeCall: Boolean) = "$value${dot(safeCall)}joinToString()"
    }

    /** `value.split(delimiter)` */
    object Split : Conversion() {

        override fun describe(value: String, safeCall: Boolean) = "$value${dot(safeCall)}split()"
    }

    /** An element which can be null: it is converted when it is not null, or it is asserted to be not null first. */
    class Nullable(val inner: Conversion, val assert: Boolean) : Conversion() {

        override val functions
            get() = inner.functions

        override fun describe(value: String, safeCall: Boolean) =
            if (assert) inner.describe("$value!!", false) else inner.describe(value, true)
    }

    class Chain(val steps: List<Conversion>) : Conversion() {

        override val functions
            get() = steps.flatMap { it.functions }

        override fun describe(value: String, safeCall: Boolean) =
            steps.fold(value) { result, step -> step.describe(result, safeCall) }
    }

    /** The [functions] are the ones of `use(...)` because of which there is no conversion. */
    class Failed(override val problem: String, override val functions: List<UsedFunction> = emptyList()) : Conversion() {

        override fun describe(value: String, safeCall: Boolean) = "<unresolved>"
    }

    protected fun dot(safeCall: Boolean) = if (safeCall) "?." else "."
}

/**
 * Finds the conversions which the functions of `use(...)` do, and the ones which the plugin knows by itself:
 * - an enum into another enum by the names of constants;
 * - a collection into another collection, with its elements converted;
 * - a collection into a string and back;
 * - `to<Type>()` of the type or of the standard library, as the KSP processor calls it.
 */
internal class Conversions(
    private val context: IrPluginContext,
    private val classes: IrClasses,
    private val file: IrFile,
    private val allowNotNullAssertion: Boolean,
    private val used: List<UsedFunction> = emptyList()
) {

    private val finder = context.finderForSource(file)

    private val iterableClass = context.irBuiltIns.iterableClass

    /** `Iterable<T>.map(transform: (T) -> R): List<R>` */
    val map by lazy { getIterableFunction("map", regularParameters = 1) }

    /** `Iterable<T>.joinToString(separator: CharSequence = ", ", ...): String` */
    val joinToString by lazy { getIterableFunction("joinToString", regularParameters = 6) }

    /** `CharSequence.split(vararg delimiters: String, ...): List<String>` */
    val split by lazy {
        finder.findFunctions(CallableId(FqName("kotlin.text"), Name.identifier("split")))
            .firstOrNull {
                val delimiters = it.owner.parameters.firstOrNull { parameter -> parameter.kind == IrParameterKind.Regular }
                delimiters?.varargElementType?.isString() == true
            }
            ?: error("kotlin.text.split(vararg String) is not found")
    }

    /**
     * A conversion of a property which the functions of `use(...)` do: of its value, or of the elements of its value.
     * It is null when they do not convert the types.
     */
    fun findDeclared(from: IrType, to: IrType): Conversion? {
        val source = from.makeNotNull()
        val destination = to.makeNotNull()
        if (used.isEmpty() || classes.isSubtype(source, destination)) {
            return null
        }
        findUsed(source, to)?.let { return it }
        val sourceElement = getElementType(source) ?: return null
        val destinationElement = getElementType(destination) ?: return null

        return getCollection(source, sourceElement, destination, destinationElement, emptyList())
            .takeIf { it.functions.isNotEmpty() }
    }

    /**
     * A conversion built into the plugin for a property, or null when the types are not the ones the plugin knows:
     * then `to<Type>()` is the only way. The result can be a [Conversion.Failed] one.
     */
    fun findBuiltIn(from: IrType, to: IrType): Conversion? {
        val source = from.makeNotNull()
        val destination = to.makeNotNull()
        if (classes.isSubtype(source, destination)) {
            return null
        }
        val sourceElement = getElementType(source)
        val destinationElement = getElementType(destination)

        return when {
            source.isEnum() && destination.isEnum() -> getEnumByName(source, destination)
            sourceElement != null && destinationElement != null ->
                getCollection(source, sourceElement, destination, destinationElement, emptyList())
            sourceElement != null && destination.isString() -> Conversion.Join(sourceElement)
            source.isString() && destinationElement != null -> getCollection(
                context.irBuiltIns.listClass.typeWith(context.irBuiltIns.stringType),
                context.irBuiltIns.stringType,
                destination,
                destinationElement,
                listOf(Conversion.Split)
            )
            else -> null
        }
    }

    /** A member `name()` of the type, or an extension `Type.name()` of the standard library, which returns [expectedType]. */
    fun findFunction(receiverType: IrType, name: String, packageName: String?, expectedType: IrType): IrSimpleFunctionSymbol? {
        val members = receiverType.classOrNull?.owner?.functions.orEmpty()
            .filter { it.name.asString() == name && it.parameters.all { parameter -> parameter.kind == IrParameterKind.DispatchReceiver } }
        val extensions = (packageName?.let(::listOf) ?: CONVERSION_PACKAGES).asSequence()
            .flatMap { finder.findFunctions(CallableId(FqName(it), Name.identifier(name))) }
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

    /**
     * A conversion of a not null value which is not a property: an element of a collection.
     * The [destination] can be null, when the element of the result can: a function of `use(...)` can return null then.
     */
    private fun find(from: IrType, destination: IrType): Conversion {
        val to = destination.makeNotNull()
        if (classes.isSubtype(from, to)) {
            return Conversion.Identity
        }
        findUsed(from, destination)?.let { return it }
        val builtIn = findBuiltIn(from, to)
        if (builtIn is Conversion.EnumByName && builtIn.unknown.isNotEmpty()) {
            return Conversion.Failed(describeUnknown(builtIn))
        }
        if (builtIn != null) {
            return builtIn
        }
        val name = "to${to.classOrNull?.owner?.name ?: return Conversion.Failed("${from.render()} can not be converted to ${to.render()}")}"

        return findFunction(from, name, null, to)?.let { Conversion.Call(it) }
            ?: Conversion.Failed("there is no $name() to convert ${from.render()} to ${to.render()}")
    }

    private fun getElement(from: IrType, to: IrType): Conversion {
        val conversion = find(from.makeNotNull(), to)
        return when {
            conversion is Conversion.Failed || !classes.isNullable(from) -> conversion
            classes.isNullable(to) -> if (conversion == Conversion.Identity) conversion else Conversion.Nullable(conversion, false)
            allowNotNullAssertion -> Conversion.Nullable(conversion, true)
            else -> Conversion.Failed("${from.render()} can be null, but ${to.render()} can not")
        }
    }

    /** The function of `use(...)` which takes a value of the [from] type and returns a value which fits the [to] type. */
    private fun findUsed(from: IrType, to: IrType): Conversion? {
        val functions = used.filter { classes.isSubtype(from, it.parameterType) && classes.isSubtype(it.returnType, to) }
        return when (functions.size) {
            0 -> null
            1 -> Conversion.Use(functions.single())
            else -> Conversion.Failed(
                "more than one function of use(...) converts ${from.render()} to ${to.render()} " +
                        "(${functions.joinToString { it.name }})",
                functions
            )
        }
    }

    private fun getEnumByName(source: IrType, destination: IrType): Conversion {
        val constants = destination.getEnumEntries().associateBy { it.name }
        val (known, unknown) = source.getEnumEntries().partition { it.name in constants }

        return Conversion.EnumByName(source, destination, known.map { it to constants.getValue(it.name) }, unknown)
    }

    /** Converts the elements, when they do not fit, and then makes the collection of the [destination] type of them. */
    private fun getCollection(
        source: IrType,
        sourceElement: IrType,
        destination: IrType,
        destinationElement: IrType,
        firstSteps: List<Conversion>
    ): Conversion {
        val steps = firstSteps.toMutableList()
        var current = source
        val element = getElement(sourceElement, destinationElement)
        if (element is Conversion.Failed) {
            return element
        }
        if (element != Conversion.Identity) {
            steps.add(Conversion.Each(element, sourceElement, destinationElement))
            current = context.irBuiltIns.listClass.typeWith(destinationElement)
        }
        if (!classes.isSubtype(current, destination)) {
            val name = destination.classOrNull?.owner?.name?.asString()?.let { "to$it" }
            steps.add(
                findCollector(name, destination, destinationElement)
                    ?: return Conversion.Failed("$COLLECTIONS_PACKAGE has no ${name ?: "function"}() to make ${destination.render()}")
            )
        }

        return steps.singleOrNull() ?: Conversion.Chain(steps)
    }

    /** `Iterable<T>.to<Collection>(): Collection<T>` of the standard library which gives the [destination] type. */
    private fun findCollector(name: String?, destination: IrType, element: IrType): Conversion? {
        for (name in (listOfNotNull(name) + COLLECTORS).distinct()) {
            for (function in finder.findFunctions(CallableId(FqName(COLLECTIONS_PACKAGE), Name.identifier(name)))) {
                val typeParameter = function.owner.typeParameters.singleOrNull() ?: continue
                if (!function.owner.isIterableExtension(regularParameters = 0)) {
                    continue
                }
                val typeArguments = mapOf(typeParameter.symbol to element)
                val type = function.owner.returnType.substitute(typeArguments)
                val elementFits = typeParameter.superTypes.all { classes.isSubtype(element, it.substitute(typeArguments)) }
                if (elementFits && classes.isSubtype(type, destination)) {
                    return Conversion.Call(function, type, listOf(element))
                }
            }
        }

        return null
    }

    private fun getIterableFunction(name: String, regularParameters: Int) =
        finder.findFunctions(CallableId(FqName(COLLECTIONS_PACKAGE), Name.identifier(name)))
            .firstOrNull { it.owner.isIterableExtension(regularParameters) }
            ?: error("$COLLECTIONS_PACKAGE.$name of Iterable is not found")

    private fun IrSimpleFunction.isIterableExtension(regularParameters: Int) =
        visibility == DescriptorVisibilities.PUBLIC &&
                parameters.count { it.kind == IrParameterKind.Regular } == regularParameters &&
                parameters.count { it.kind != IrParameterKind.Regular } == 1 &&
                parameters.any { it.kind == IrParameterKind.ExtensionReceiver && it.type.classOrNull == iterableClass }

    private fun IrType.isEnum() = classOrNull?.owner?.isEnumClass == true

    private fun IrType.getEnumEntries(): List<IrEnumEntry> {
        val irClass = classOrNull!!.owner
        classes.recordUse(irClass)
        return irClass.declarations.filterIsInstance<IrEnumEntry>()
    }

    /** `T` of `Iterable<T>` which the type is, or null when it is not an `Iterable`. */
    private fun getElementType(type: IrType): IrType? =
        classes.findSuperType(type) { it == iterableClass }?.arguments?.singleOrNull()?.let {
            classes.withoutFlexibleNullability(it.typeOrNull ?: context.irBuiltIns.anyNType)
        }

    /** `LEFT of test.Side has no constant with the same name in test.Direction` */
    fun describeUnknown(conversion: Conversion.EnumByName): String {
        val names = conversion.unknown.joinToString { it.name.asString() }
        val problem = if (conversion.unknown.size == 1) "has no constant with the same name" else "have no constants with the same names"

        return "$names of ${conversion.sourceType.render()} $problem in ${conversion.type.render()}"
    }

    private companion object {
        const val COLLECTIONS_PACKAGE = "kotlin.collections"
        val CONVERSION_PACKAGES = listOf("kotlin", "kotlin.text", COLLECTIONS_PACKAGE)
        val COLLECTORS = listOf("toList", "toMutableList", "toSet", "toMutableSet")
    }
}
