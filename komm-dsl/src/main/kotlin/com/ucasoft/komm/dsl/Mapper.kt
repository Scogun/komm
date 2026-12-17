package com.ucasoft.komm.dsl

import kotlin.jvm.JvmName

/**
 * Declares a mapping from [S] to [D]. The KOMM compiler plugin replaces the call with the mapping function.
 *
 * Every constructor parameter and every mutable property of [D] is filled from the same-named property of [S],
 * unless the [block] says otherwise. A constructor parameter without a source keeps its default value.
 *
 * ```
 * val toDestination = mapper<Source, Destination> {
 *     Destination::name from Source::title
 *     Destination::age ifNull { 18 }
 * }
 * val destination = toDestination(source)
 * ```
 *
 * [tryAutoCast] and [allowNotNullAssertion] must be constants. They mean the same as in `MapConfiguration`.
 *
 * @param tryAutoCast convert a source value when its type does not fit: with `to<Type>()`, an enum by the names
 * of its constants, a collection by its elements, a collection into a string and back.
 * @param allowNotNullAssertion use `!!` when a nullable source goes into a non-null property.
 */
fun <S, D> mapper(
    tryAutoCast: Boolean = true,
    allowNotNullAssertion: Boolean = false,
    block: MapperBuilder<S, D, Unit>.() -> Unit = {}
): (S) -> D = pluginIsRequired()

/**
 * Declares a mapping from [S] to [D] which needs a context [C]: the lambdas of the [block] get it as `this`.
 *
 * ```
 * val toDestination = mapper<Source, Destination, Lookup> {
 *     Destination::category from { categories[it.categoryId] }
 * }
 * val destination = toDestination(source, lookup)
 * ```
 *
 * @see mapper
 */
@JvmName("contextMapper")
fun <S, D, C> mapper(
    tryAutoCast: Boolean = true,
    allowNotNullAssertion: Boolean = false,
    block: MapperBuilder<S, D, C>.() -> Unit = {}
): (S, C) -> D = pluginIsRequired()

internal fun pluginIsRequired(): Nothing =
    throw NotImplementedError("The KOMM compiler plugin is not applied: this call had to be replaced during compilation.")
