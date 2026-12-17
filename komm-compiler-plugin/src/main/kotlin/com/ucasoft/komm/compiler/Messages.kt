package com.ucasoft.komm.compiler

import com.ucasoft.komm.logic.ClassInfo
import com.ucasoft.komm.logic.Diagnostic
import com.ucasoft.komm.logic.PropertyInfo

/** Messages of the planner diagnostics in terms of the builder DSL. */
internal fun Diagnostic.getMessage(source: ClassInfo, destination: ClassInfo): String = when (this) {
    is Diagnostic.DuplicateSourceName ->
        "${owner.simpleName} has more than one property named '$name'."
    is Diagnostic.EmbeddedSourceMissing ->
        "${owner.simpleName} has no property '$name' to embed."
    is Diagnostic.EmbeddedSourceNotProperty ->
        "'$name' of ${owner.simpleName} is not a property, so it can not be embedded."
    is Diagnostic.EmbeddedSourceNotClass ->
        "'$name' of ${owner.simpleName} is not of a class type, so it can not be embedded."
    is Diagnostic.AmbiguousEmbeddedSource ->
        "'$name' is found in more than one embedded source (${candidates.joinToString()}). " +
                "Add an explicit rule: ${destination.simpleName}::${slot.name} from { ... }."
    is Diagnostic.NoMapping ->
        "There is no source for '${slot.name}': ${source.simpleName} has no property '$sourceName'. " +
                "Add a rule: ${destination.simpleName}::${slot.name} from { ... }."
    is Diagnostic.NoSourceForRule ->
        "${source.simpleName} has no property '$sourceName' for '${slot.name}'."
    is Diagnostic.IgnoredWithoutDefault ->
        "'${slot.name}' can not be ignored: it is a constructor parameter without a default value."
    is Diagnostic.AutoCastDisabled ->
        "'${this.source.ref}' (${this.source.ref.property.type}) does not fit '${slot.name}' (${slot.type}) and tryAutoCast is off. " +
                "Add a rule: ${destination.simpleName}::${slot.name} from { ... }."
    is Diagnostic.NotNullAssertionNotAllowed ->
        "'${this.source.ref}' can be null, but '${slot.name}' can not. " +
                "Add ifNull { ... } to the rule of '${slot.name}' or set allowNotNullAssertion = true."
    is Diagnostic.RedundantNullSubstitute ->
        "ifNull is redundant for '${slot.name}': '${this.source}' is never null."
}

/** The destination property the diagnostic is about, when it is about one. */
internal val Diagnostic.slot: PropertyInfo?
    get() = when (this) {
        is Diagnostic.AmbiguousEmbeddedSource -> slot
        is Diagnostic.NoMapping -> slot
        is Diagnostic.NoSourceForRule -> slot
        is Diagnostic.IgnoredWithoutDefault -> slot
        is Diagnostic.AutoCastDisabled -> slot
        is Diagnostic.NotNullAssertionNotAllowed -> slot
        is Diagnostic.RedundantNullSubstitute -> slot
        is Diagnostic.DuplicateSourceName,
        is Diagnostic.EmbeddedSourceMissing,
        is Diagnostic.EmbeddedSourceNotProperty,
        is Diagnostic.EmbeddedSourceNotClass -> null
    }
