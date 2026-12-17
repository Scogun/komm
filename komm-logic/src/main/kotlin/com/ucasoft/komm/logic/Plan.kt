package com.ucasoft.komm.logic

/** A source property, optionally reached through an embedded property of the source. */
class SourceRef(val embedded: PropertyInfo?, val property: PropertyInfo) {

    val path: List<String>
        get() = listOfNotNull(embedded?.name, property.name)

    val isNullable: Boolean
        get() = property.type.nullable || embedded?.type?.nullable ?: false

    override fun toString() = path.joinToString(".")
}

/** How nullable steps of a source path are read. */
enum class Access {

    /** `a.b` */
    Plain,

    /** `a?.b`: only a nullable embedded step is affected. */
    Safe,

    /** `a!!.b!!`: only nullable steps are affected. */
    AssertNotNull
}

sealed class CastKind {

    /** Call `name()` on the source value, with a safe call when [safeCall] is set. */
    class Function(val name: String, val packageName: String?, val safeCall: Boolean) : CastKind()

    /**
     * A cast found by [TypeRelations.findCast]. [sourceType] is the type the cast was found for.
     *
     * The inner source of the cast is read as it is declared: a cast which looks at nullability itself needs no more.
     * A cast which converts a non-null value only reads the source with [access] and is applied
     * through a safe call when [safeCall] is set, exactly as [Function] is.
     */
    class Plugin(
        val handle: Any,
        val sourceType: TypeInfo,
        val safeCall: Boolean = false,
        val access: Access = Access.Plain
    ) : CastKind()
}

/** A cast found by a frontend which can show itself in [describe]. */
interface DescribedCast {

    /** A readable form of the cast applied to the [value], e.g. `value.map { it.toInt() }`. */
    fun describe(value: String, safeCall: Boolean): String
}

sealed class ValueSource {

    class Direct(val ref: SourceRef, val access: Access) : ValueSource()

    class Cast(val inner: Direct, val kind: CastKind) : ValueSource()

    /** [handle] converts the value of [inner]. */
    class Convert(val handle: Any, val inner: Direct) : ValueSource()

    /** [handle] produces the value on its own. */
    class Explicit(val handle: Any) : ValueSource()

    /** `inner ?: handle` */
    class NullSubstitute(val inner: ValueSource, val handle: Any) : ValueSource()

    /** The slot is not assigned: its default value or initializer stays. */
    object Skip : ValueSource()

    /** No valid mapping: an error diagnostic has been reported. */
    object Unresolved : ValueSource()
}

class SlotPlan(val slot: PropertyInfo, val source: ValueSource)

class MappingPlan(val slots: List<SlotPlan>, val diagnostics: List<Diagnostic>) {

    val hasErrors: Boolean
        get() = diagnostics.any { it.severity == Severity.Error }
}
