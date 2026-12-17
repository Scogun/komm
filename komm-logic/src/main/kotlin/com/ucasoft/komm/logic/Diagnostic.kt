package com.ucasoft.komm.logic

enum class Severity {
    Error,
    Warning
}

/** Codes with data. Each frontend writes its own message (`add @NullSubstitute` vs `add ifNull { }`). */
sealed class Diagnostic(val severity: Severity = Severity.Error) {

    /** Two source properties answer to [name]. */
    class DuplicateSourceName(val name: String, val owner: ClassInfo) : Diagnostic()

    class EmbeddedSourceMissing(val name: String, val owner: ClassInfo) : Diagnostic()

    class EmbeddedSourceNotProperty(val name: String, val owner: ClassInfo) : Diagnostic()

    class EmbeddedSourceNotClass(val name: String, val owner: ClassInfo) : Diagnostic()

    /** More than one embedded source has a property named [name], and the source itself has none. */
    class AmbiguousEmbeddedSource(val slot: PropertyInfo, val name: String, val candidates: List<SourceRef>) :
        Diagnostic()

    /** A required slot has no source. [sourceName] differs from the slot name when it came from a rule. */
    class NoMapping(val slot: PropertyInfo, val sourceName: String) : Diagnostic()

    /** A rule of the slot points to a source property that does not exist. */
    class NoSourceForRule(val slot: PropertyInfo, val sourceName: String) : Diagnostic()

    /** The slot is ignored, but it has no default value to fall back to. */
    class IgnoredWithoutDefault(val slot: PropertyInfo) : Diagnostic()

    class AutoCastDisabled(val slot: PropertyInfo, val source: ValueSource.Direct) : Diagnostic()

    class NotNullAssertionNotAllowed(val slot: PropertyInfo, val source: ValueSource.Direct) : Diagnostic()

    /** A null substitute is declared, but the source can not be null. */
    class RedundantNullSubstitute(val slot: PropertyInfo, val source: SourceRef) : Diagnostic(Severity.Warning)
}
