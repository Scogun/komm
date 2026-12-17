package com.ucasoft.komm.dsl.exposed

import com.ucasoft.komm.dsl.RulesBuilder
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.Table

/**
 * Declares a mapping from a row of the table [T] to [D]. The KOMM compiler plugin with its Exposed plugin
 * replaces the call with the mapping function.
 *
 * Every constructor parameter and every mutable property of [D] is filled from the same-named column of [T],
 * unless the [block] says otherwise: `id = row[Users.id]`. The rules are the same as in `mapper` of `komm-dsl`;
 * `it` of a lambda is the row.
 *
 * ```
 * object Users : Table() {
 *     val id = integer("id")
 *     val userName = varchar("name", 50)
 *     val age = integer("age").nullable()
 * }
 *
 * val toUser = rowMapper<Users, User> {
 *     User::name from Users::userName
 *     User::age ifNull { 18 }
 * }
 * val users = Users.selectAll().map(toUser)
 * ```
 *
 * [T] has to be an object. [tryAutoCast] and [allowNotNullAssertion] must be constants.
 *
 * @param tryAutoCast convert a value of a column when its type does not fit, as `mapper` does.
 * @param allowNotNullAssertion use `!!` when a nullable column goes into a non-null property.
 */
fun <T : Table, D> rowMapper(
    tryAutoCast: Boolean = true,
    allowNotNullAssertion: Boolean = false,
    block: RulesBuilder<T, ResultRow, D, Unit>.() -> Unit = {}
): (ResultRow) -> D = pluginIsRequired()

/**
 * Declares a mapping from a row of the table [T] to [D] which needs a context [C]:
 * the lambdas of the [block] get it as `this`.
 *
 * ```
 * val toUser = rowMapper<Users, User, Lookup> {
 *     User::role from { roles[it[Users.roleId]] }
 * }
 * val users = Users.selectAll().map { toUser(it, lookup) }
 * ```
 *
 * @see rowMapper
 */
@JvmName("contextRowMapper")
fun <T : Table, D, C> rowMapper(
    tryAutoCast: Boolean = true,
    allowNotNullAssertion: Boolean = false,
    block: RulesBuilder<T, ResultRow, D, C>.() -> Unit = {}
): (ResultRow, C) -> D = pluginIsRequired()

private fun pluginIsRequired(): Nothing = throw NotImplementedError(
    "The KOMM compiler plugin with its Exposed plugin is not applied: this call had to be replaced during compilation."
)
