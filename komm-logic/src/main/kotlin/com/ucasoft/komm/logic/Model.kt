package com.ucasoft.komm.logic

/**
 * Frontend neutral description of a type.
 *
 * [handle] is opaque for the planner: a frontend stores its own type object there (KSType, IrType, ...)
 * and reads it back in [TypeRelations] and in its renderer. It does not take part in equality.
 */
class TypeInfo(
    val fqName: String,
    val nullable: Boolean = false,
    val args: List<TypeInfo> = emptyList(),
    val handle: Any? = null
) {

    val simpleName: String
        get() = fqName.substringAfterLast('.')

    fun withNullability(nullable: Boolean) =
        if (nullable == this.nullable) this else TypeInfo(fqName, nullable, args, handle)

    override fun equals(other: Any?) =
        other is TypeInfo && fqName == other.fqName && nullable == other.nullable && args == other.args

    override fun hashCode() = (fqName.hashCode() * 31 + nullable.hashCode()) * 31 + args.hashCode()

    override fun toString() = buildString {
        append(fqName)
        if (args.isNotEmpty()) {
            append(args.joinToString(", ", "<", ">"))
        }
        if (nullable) {
            append('?')
        }
    }
}

/**
 * A property of a mapped class. The same shape describes both sides:
 * - destination: a slot to fill ([isCtorParam], [hasDefault], [hasPublicSetter]);
 * - source: a value to read ([aliases], [isGetter], [rules]).
 *
 * The type is computed on first use, because resolving it can be expensive or can fail in a frontend,
 * and many slots (explicit ones) never need it.
 */
class PropertyInfo(
    val name: String,
    type: () -> TypeInfo,
    val isCtorParam: Boolean = false,
    val hasDefault: Boolean = false,
    val hasPublicSetter: Boolean = false,
    /** Extra names this source property answers to (e.g. `@MapName` on the source side). */
    val aliases: List<String> = emptyList(),
    /** A parameterless function exposed as a property (Java getter). It wins over a property with the same name. */
    val isGetter: Boolean = false,
    /** Rules declared on the source side. They are used when the destination slot declares none. */
    val rules: MemberRules? = null,
    /** A null substitute is declared for this property, whether or not it applies to the current mapping. */
    val declaresNullSubstitute: Boolean = false,
    val handle: Any? = null
) {

    constructor(
        name: String,
        type: TypeInfo,
        isCtorParam: Boolean = false,
        hasDefault: Boolean = false,
        hasPublicSetter: Boolean = false,
        aliases: List<String> = emptyList(),
        isGetter: Boolean = false,
        rules: MemberRules? = null,
        declaresNullSubstitute: Boolean = false,
        handle: Any? = null
    ) : this(
        name,
        { type },
        isCtorParam,
        hasDefault,
        hasPublicSetter,
        aliases,
        isGetter,
        rules,
        declaresNullSubstitute,
        handle
    )

    val type: TypeInfo by lazy(LazyThreadSafetyMode.NONE, type)

    override fun toString() = name
}

class ClassInfo(
    val fqName: String,
    val properties: List<PropertyInfo>,
    val handle: Any? = null
) {

    val simpleName: String
        get() = fqName.substringAfterLast('.')

    override fun toString() = fqName
}

class MappingConfig(
    /** Try to convert a source value when its type is not assignable to the slot. */
    val tryAutoCast: Boolean = true,
    /** Allow `!!` when a nullable source goes into a non-null slot. */
    val allowNotNullAssertion: Boolean = false,
    /** An explicit value is used only when there is no source property (instead of always). */
    val explicitAsFallback: Boolean = false,
    /** A constructor parameter without a source is left to its default value instead of being an error. */
    val useConstructorDefaults: Boolean = false,
    /** A source name or a null substitute that points to a missing source is an error for every slot. */
    val strictOverrides: Boolean = false
)

/** A function to call for an auto cast instead of `to<DestinationType>()`. An empty [name] keeps the default name. */
class CastFunction(val packageName: String, val name: String = "")

/**
 * Rules for one destination slot. The handles are opaque: only the renderer of a frontend knows how to call them.
 *
 * The planner reads the properties in a fixed order and only when it needs them,
 * so a frontend may compute them lazily and may fail while doing so.
 */
interface SlotRules {

    /** A value that does not come from a source property (a resolver, a lambda, ...). */
    val explicit: Any?
        get() = null

    /** The source property name, when it differs from the slot name. */
    val sourceName: String?
        get() = null

    /** Do not map the slot at all. */
    val ignore: Boolean
        get() = false

    /** Rules about the matched source value. */
    val member: MemberRules?
        get() = null
}

/** Rules applied to the source value matched for a slot. */
interface MemberRules {

    /** Converts the matched source value. */
    val converter: Any?

    val castFunction: CastFunction?

    /** Provides the value when the matched source value is null. */
    val nullSubstitute: Any?

    /**
     * Options of a cast found by [TypeRelations.findCast]: opaque, read by the renderer of the frontend.
     * As a rule about a source value, they need a source to exist.
     */
    val castOptions: Any?
        get() = null
}

/** Plain data implementation of [SlotRules]. */
class Override(
    override val explicit: Any? = null,
    override val sourceName: String? = null,
    override val ignore: Boolean = false,
    override val converter: Any? = null,
    override val castFunction: CastFunction? = null,
    override val nullSubstitute: Any? = null,
    override val castOptions: Any? = null
) : SlotRules, MemberRules {

    override val member: MemberRules?
        get() = if (converter != null || castFunction != null || nullSubstitute != null || castOptions != null) this else null
}

/** Everything about one source/destination pair. Multi-source filtering is done by the frontend before this point. */
class MappingSpec(
    val source: ClassInfo,
    val destination: ClassInfo,
    /** Rules by destination slot name. */
    val overrides: Map<String, SlotRules> = emptyMap(),
    /** Names of source properties whose own properties can be used as sources too. */
    val embedded: List<String> = emptyList(),
    val config: MappingConfig = MappingConfig()
)

/** Type knowledge that only a frontend has. */
interface TypeRelations {

    fun isAssignable(from: TypeInfo, to: TypeInfo): Boolean

    /**
     * A frontend specific cast between the types (e.g. a plugin or a conversion built into the frontend).
     * The result is passed back in [CastKind.Plugin]. It is asked for only when the types do not fit and auto cast is on.
     */
    fun findCast(from: TypeInfo, to: TypeInfo): Any? = null

    /**
     * A cast between the types which the rules of the mapping declare, e.g. a function given to convert values.
     * Unlike [findCast], it is not an automatic one: it is used when auto cast is off too. It wins over [findCast].
     */
    fun findDeclaredCast(from: TypeInfo, to: TypeInfo): Any? = null

    /** The class whose properties are reachable through an embedded [property], or null when its type is not a class. */
    fun embeddedClass(property: PropertyInfo): ClassInfo? = null
}
