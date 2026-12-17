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
    infix fun <T> KProperty1<D, T>.ifNull(value: C.(S) -> T): Unit = pluginIsRequired()

    /**
     * Computes the property only when the source property is null.
     *
     * ```
     * Destination::id from Source::userId ifNull { nextId() }
     * ```
     */
    infix fun <T> SourceRule<S, C, T>.ifNull(value: C.(S) -> T): Unit = pluginIsRequired()

    /**
     * Lets the properties of the given source properties be used as sources too (the first nested level only).
     * A property of the source itself wins over an embedded one.
     */
    fun embedded(vararg sources: KProperty1<S, *>): Unit = pluginIsRequired()

    /** Leaves the properties to their default values or initializers. */
    fun ignore(vararg properties: KProperty1<D, *>): Unit = pluginIsRequired()
}

/** The result of `Destination::property from Source::property`, which `ifNull` can follow. */
class SourceRule<S, C, T> private constructor()
