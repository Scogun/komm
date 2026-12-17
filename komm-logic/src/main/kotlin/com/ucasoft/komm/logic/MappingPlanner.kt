package com.ucasoft.komm.logic

/**
 * Decides where the value of every destination slot comes from.
 *
 * [report] receives diagnostics as they are found. A frontend may throw from it to stop at the first error;
 * otherwise planning goes on and the slot becomes [ValueSource.Unresolved].
 */
class MappingPlanner(
    private val spec: MappingSpec,
    private val types: TypeRelations,
    private val report: (Diagnostic) -> Unit
) {

    private val config = spec.config

    private val sourceProperties = sourcePropertiesOf(spec.source)

    private val embeddedSourceProperties = embeddedSourceProperties()

    /** Constructor parameters. */
    val constructorSlots = spec.destination.properties.filter { it.isCtorParam }

    /** Properties assigned after construction. */
    val bodySlots = spec.destination.properties.filter { !it.isCtorParam && it.hasPublicSetter }

    fun planSlot(slot: PropertyInfo): ValueSource {
        val rules = spec.overrides[slot.name]
        val explicit = rules?.explicit
        if (!config.explicitAsFallback && explicit != null) {
            return ValueSource.Explicit(explicit)
        }
        if (rules?.ignore == true) {
            return ignore(slot)
        }

        val sourceName = rules?.sourceName ?: slot.name
        val source = when (val found = findSource(slot, sourceName)) {
            is Found.Source -> found.ref
            Found.Ambiguous -> return ValueSource.Unresolved
            Found.Nothing -> return planWithoutSource(slot, rules, explicit, sourceName)
        }

        val member = rules?.member ?: source.property.rules
        val converter = member?.converter
        val function = member?.castFunction
        val nullSubstitute = member?.nullSubstitute
        return when {
            converter != null -> ValueSource.Convert(converter, ValueSource.Direct(source, Access.Plain))
            nullSubstitute != null -> {
                val inner = cast(slot, source, function, useSafeAccess = true)
                if (inner == ValueSource.Unresolved) inner else ValueSource.NullSubstitute(inner, nullSubstitute)
            }
            else -> cast(slot, source, function, useSafeAccess = false)
        }
    }

    private fun ignore(slot: PropertyInfo): ValueSource {
        if (slot.isCtorParam && !slot.hasDefault) {
            report(Diagnostic.IgnoredWithoutDefault(slot))
            return ValueSource.Unresolved
        }
        return ValueSource.Skip
    }

    private fun planWithoutSource(
        slot: PropertyInfo,
        rules: SlotRules?,
        explicit: Any?,
        sourceName: String
    ): ValueSource {
        if (explicit != null) {
            return ValueSource.Explicit(explicit)
        }
        if (config.strictOverrides && rules?.needsSource() == true) {
            report(Diagnostic.NoSourceForRule(slot, sourceName))
            return ValueSource.Unresolved
        }
        if (!slot.isCtorParam || (config.useConstructorDefaults && slot.hasDefault)) {
            return ValueSource.Skip
        }
        report(Diagnostic.NoMapping(slot, sourceName))
        return ValueSource.Unresolved
    }

    private fun SlotRules.needsSource() =
        sourceName != null || member?.let { it.nullSubstitute != null || it.castOptions != null } == true

    private fun findSource(slot: PropertyInfo, sourceName: String): Found {
        sourceProperties[sourceName]?.let { return Found.Source(SourceRef(null, it)) }

        val embedded = embeddedSourceProperties[sourceName] ?: return Found.Nothing
        if (embedded.size > 1) {
            report(Diagnostic.AmbiguousEmbeddedSource(slot, sourceName, embedded))
            return Found.Ambiguous
        }

        return Found.Source(embedded.first())
    }

    private fun cast(
        slot: PropertyInfo,
        source: SourceRef,
        function: CastFunction?,
        useSafeAccess: Boolean
    ): ValueSource {
        if (useSafeAccess) {
            // Keeps the order in which a frontend is asked for types.
            source.embedded?.type
        }
        val destinationType = slot.type
        val sourceType = source.property.type
        val sourceIsNullable = source.isNullable
        val effectiveSourceType = sourceType.withNullability(sourceIsNullable)
        val direct = ValueSource.Direct(source, if (useSafeAccess) Access.Safe else Access.Plain)

        if (useSafeAccess && !sourceIsNullable) {
            report(Diagnostic.RedundantNullSubstitute(slot, source))
        }

        if (types.isAssignable(effectiveSourceType, destinationType)) {
            return if (sourceIsNullable && destinationType.nullable) {
                ValueSource.Direct(source, Access.Safe)
            } else {
                direct
            }
        }

        val declaredCast = types.findDeclaredCast(effectiveSourceType, destinationType)
        if (declaredCast == null && !config.tryAutoCast) {
            report(Diagnostic.AutoCastDisabled(slot, direct))
            return ValueSource.Unresolved
        }

        if (!useSafeAccess && !canMapNullableSource(slot, source, sourceIsNullable)) {
            report(Diagnostic.NotNullAssertionNotAllowed(slot, direct))
            return ValueSource.Unresolved
        }

        val useSafeCall = sourceIsNullable && (useSafeAccess || destinationType.nullable)
        val access = when {
            useSafeCall -> Access.Safe
            sourceIsNullable -> Access.AssertNotNull
            else -> direct.access
        }

        (declaredCast ?: types.findCast(effectiveSourceType, destinationType))?.let {
            return ValueSource.Cast(direct, CastKind.Plugin(it, effectiveSourceType, useSafeCall, access))
        }

        if (sourceIsNullable && types.isAssignable(sourceType.withNullability(false), destinationType)) {
            return if (useSafeAccess) direct else ValueSource.Direct(source, Access.AssertNotNull)
        }

        val defaultFunctionName = "to${destinationType.simpleName}"
        val functionName = function?.name?.ifEmpty { defaultFunctionName } ?: defaultFunctionName

        return ValueSource.Cast(
            ValueSource.Direct(source, access),
            CastKind.Function(functionName, function?.packageName, useSafeCall)
        )
    }

    private fun canMapNullableSource(slot: PropertyInfo, source: SourceRef, sourceIsNullable: Boolean): Boolean {
        if (!sourceIsNullable || slot.type.nullable || config.allowNotNullAssertion) {
            return true
        }

        return slot.declaresNullSubstitute || source.property.declaresNullSubstitute
    }

    private fun sourcePropertiesOf(owner: ClassInfo): Map<String, PropertyInfo> {
        val result = mutableMapOf<String, PropertyInfo>()
        for (property in owner.properties) {
            if (property.isGetter) {
                continue
            }
            for (name in listOf(property.name) + property.aliases) {
                if (result.containsKey(name)) {
                    report(Diagnostic.DuplicateSourceName(name, owner))
                } else {
                    result[name] = property
                }
            }
        }
        for (property in owner.properties) {
            if (property.isGetter) {
                result[property.name] = property
            }
        }
        return result
    }

    private fun embeddedSourceProperties(): Map<String, List<SourceRef>> {
        val result = mutableMapOf<String, MutableList<SourceRef>>()
        for (name in spec.embedded) {
            val embedded = sourceProperties[name]
            if (embedded == null) {
                report(Diagnostic.EmbeddedSourceMissing(name, spec.source))
                continue
            }
            if (embedded.isGetter) {
                report(Diagnostic.EmbeddedSourceNotProperty(name, spec.source))
                continue
            }
            val embeddedClass = types.embeddedClass(embedded)
            if (embeddedClass == null) {
                report(Diagnostic.EmbeddedSourceNotClass(name, spec.source))
                continue
            }
            sourcePropertiesOf(embeddedClass).forEach {
                result.getOrPut(it.key) { mutableListOf() }.add(SourceRef(embedded, it.value))
            }
        }
        return result
    }

    private sealed class Found {

        class Source(val ref: SourceRef) : Found()

        object Ambiguous : Found()

        object Nothing : Found()
    }
}

/** Plans every slot and collects all diagnostics. */
fun plan(spec: MappingSpec, types: TypeRelations): MappingPlan {
    val diagnostics = mutableListOf<Diagnostic>()
    val planner = MappingPlanner(spec, types) { diagnostics.add(it) }
    val slots = (planner.constructorSlots + planner.bodySlots).map { SlotPlan(it, planner.planSlot(it)) }
    return MappingPlan(slots, diagnostics)
}
