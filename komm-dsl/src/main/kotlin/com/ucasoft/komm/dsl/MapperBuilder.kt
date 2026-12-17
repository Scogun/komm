package com.ucasoft.komm.dsl

import kotlin.reflect.KProperty1

@DslMarker
annotation class MapperDsl

/**
 * The rules of one mapping from [S] to [D] with a context [C].
 *
 * Nothing here is executed: the KOMM compiler plugin reads the calls and builds the mapping from them.
 * So the block must be a plain list of rules, and a lambda can not use anything declared inside the block.
 */
@MapperDsl
class MapperBuilder<S, D, C> private constructor() {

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
    infix fun <T> KProperty1<D, T>.from(source: KProperty1<S, *>): SourceRule<S, C, T> = pluginIsRequired()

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
    fun embedded(vararg sources: KProperty1<S, *>): Unit = pluginIsRequired()

    /** Leaves the properties to their default values or initializers. */
    fun ignore(vararg properties: KProperty1<D, *>): Unit = pluginIsRequired()
}

/** A rule about a property which is taken from the source. More rules about its value can follow: `ifNull`, `ifUnknown`, `delimiter`. */
class SourceRule<S, C, T> private constructor()
