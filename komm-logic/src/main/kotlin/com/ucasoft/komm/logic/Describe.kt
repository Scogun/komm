package com.ucasoft.komm.logic

/** A readable form of the value, e.g. `account?.name?.toInt() ?: <substitute>`. Handles are not shown. */
fun ValueSource.describe(): String = when (this) {
    is ValueSource.Direct -> describeAccess()
    is ValueSource.Cast -> when (kind) {
        is CastKind.Function -> "${inner.describeAccess()}${if (kind.safeCall) "?." else "."}${kind.name}()"
        is CastKind.Plugin -> when (val cast = kind.handle) {
            is DescribedCast -> cast.describe(ValueSource.Direct(inner.ref, kind.access).describeAccess(), kind.safeCall)
            else -> "<cast>(${inner.describeAccess()})"
        }
    }
    is ValueSource.Convert -> "<convert>(${inner.describeAccess()})"
    is ValueSource.Explicit -> "<explicit>"
    is ValueSource.NullSubstitute -> "${inner.describe()} ?: <substitute>"
    ValueSource.Skip -> "<default>"
    ValueSource.Unresolved -> "<unresolved>"
}

/** One line per slot: `name <- value`. */
fun MappingPlan.describe(): String = slots.joinToString("\n") { "${it.slot.name} <- ${it.source.describe()}" }

private fun ValueSource.Direct.describeAccess(): String {
    val property = ref.property.name + if (access == Access.AssertNotNull && ref.property.type.nullable) "!!" else ""
    val embedded = ref.embedded ?: return property
    val mark = when {
        !embedded.type.nullable -> ""
        access == Access.Safe -> "?"
        access == Access.AssertNotNull -> "!!"
        else -> ""
    }

    return "${embedded.name}$mark.$property"
}
