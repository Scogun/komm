package com.ucasoft.komm.dsl

import kotlin.reflect.KProperty0
import kotlin.reflect.KProperty1

@DslMarker
annotation class MapperDsl

/**
 * The rules of one mapping into [D] with a context [C].
 *
 * [P] is the type whose properties are the sources, and [S] is the value which the mapping function takes.
 * They are the same type in [MapperBuilder]. They differ when a plugin of the KOMM compiler plugin reads the properties
 * from another value, e.g. the columns of a database table from a row of it.
 *
 * Nothing here is executed: the KOMM compiler plugin reads the calls and builds the mapping from them.
 * So the block must be a plain list of rules, and a lambda can not use anything declared inside the block.
 */
@MapperDsl
class RulesBuilder<P, S, D, C> private constructor() {

    /**
     * Always computes the property. `this` is the context, `it` is the source.
     *
     * ```
     * Destination::dateTime from { Instant.fromEpochMilliseconds(it.date) }
     * ```
     */
    infix fun <T> KProperty1<D, T>.from(value: C.(S) -> T): Unit = pluginIsRequired()

    /**
     * Takes the property from a [source] property with another name.
     *
     * ```
     * Destination::id from Source::userId
     * ```
     */
    infix fun <T> KProperty1<D, T>.from(source: KProperty1<P, *>): SourceRule<S, C, T> = pluginIsRequired()

    /**
     * Takes the property from a property of the source which is an object, as a table of a database is:
     * `Object::property` is a reference to the property of that very object.
     *
     * ```
     * User::name from Users::userName
     * ```
     */
    infix fun <T> KProperty1<D, T>.from(source: KProperty0<*>): SourceRule<S, C, T> = pluginIsRequired()

    /**
     * Computes the property only when the same-named source property is null.
     *
     * ```
     * Destination::id ifNull { nextId() }
     * ```
     */
    infix fun <T> KProperty1<D, T>.ifNull(value: C.(S) -> T): SourceRule<S, C, T> = pluginIsRequired()

    /**
     * Computes the property only when the source property is null.
     *
     * ```
     * Destination::id from Source::userId ifNull { nextId() }
     * ```
     */
    infix fun <T> SourceRule<S, C, T>.ifNull(value: C.(S) -> T): SourceRule<S, C, T> = pluginIsRequired()

    /**
     * Computes an enum property when the enum constant of the same-named source property
     * has no constant with the same name in the enum of the property.
     *
     * ```
     * Destination::direction ifUnknown { Direction.OTHER }
     * ```
     */
    infix fun <T> KProperty1<D, T>.ifUnknown(value: C.(S) -> T): SourceRule<S, C, T> = pluginIsRequired()

    /**
     * Computes an enum property when the enum constant of the source property
     * has no constant with the same name in the enum of the property.
     *
     * ```
     * Destination::direction from Source::heading ifNull { Direction.NONE } ifUnknown { Direction.OTHER }
     * ```
     */
    infix fun <T> SourceRule<S, C, T>.ifUnknown(value: C.(S) -> T): SourceRule<S, C, T> = pluginIsRequired()

    /**
     * Sets the delimiter which joins a collection of the same-named source property into a string property,
     * or splits a string into a collection property. It is `", "` without this rule.
     *
     * ```
     * Destination::tags delimiter ";"
     * ```
     */
    infix fun <T> KProperty1<D, T>.delimiter(value: String): SourceRule<S, C, T> = pluginIsRequired()

    /**
     * Sets the delimiter which joins a collection of the source property into a string property,
     * or splits a string into a collection property. It is `", "` without this rule.
     *
     * ```
     * Destination::tags from Source::labels delimiter ";"
     * ```
     */
    infix fun <T> SourceRule<S, C, T>.delimiter(value: String): SourceRule<S, C, T> = pluginIsRequired()

    /**
     * Lets the properties of the given source properties be used as sources too (the first nested level only).
     * A property of the source itself wins over an embedded one.
     */
    fun embedded(vararg sources: KProperty1<P, *>): Unit = pluginIsRequired()

    /**
     * Converts values with the given functions, which other mappers are: a value which does not fit a property
     * goes through the function which takes its type and returns the type of the property.
     * The elements of a collection are converted in the same way.
     *
     * ```
     * val toAddress = mapper<Address, AddressDto>()
     * val toOrder = mapper<Order, OrderDto> {
     *     use(toAddress)
     * }
     * ```
     *
     * A function takes a value, or a value and the context of this mapper:
     * `(Value) -> Result`, `(Value, C) -> Result` or `C.(Value) -> Result`. It is not given a null value.
     * A function wins over the conversions which the plugin does by itself, and it works when `tryAutoCast` is off.
     */
    fun use(vararg functions: Function<*>): Unit = pluginIsRequired()

    /** Leaves the properties to their default values or initializers. */
    fun ignore(vararg properties: KProperty1<D, *>): Unit = pluginIsRequired()
}

/** The rules of one mapping from [S] to [D] with a context [C]. */
typealias MapperBuilder<S, D, C> = RulesBuilder<S, S, D, C>

/** A rule about a property which is taken from the source. More rules about its value can follow: `ifNull`, `ifUnknown`, `delimiter`. */
class SourceRule<S, C, T> private constructor()
