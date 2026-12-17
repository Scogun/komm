package com.ucasoft.komm.processor

import com.google.devtools.ksp.isPrivate
import com.google.devtools.ksp.symbol.*
import com.squareup.kotlinpoet.ksp.toTypeName
import com.ucasoft.komm.abstractions.KOMMContextConverter
import com.ucasoft.komm.abstractions.KOMMContextResolver
import com.ucasoft.komm.annotations.*
import com.ucasoft.komm.logic.Access
import com.ucasoft.komm.logic.CastFunction
import com.ucasoft.komm.logic.CastKind
import com.ucasoft.komm.logic.ClassInfo
import com.ucasoft.komm.logic.Diagnostic
import com.ucasoft.komm.logic.MappingConfig
import com.ucasoft.komm.logic.MappingPlanner
import com.ucasoft.komm.logic.MappingSpec
import com.ucasoft.komm.logic.MemberRules
import com.ucasoft.komm.logic.PropertyInfo
import com.ucasoft.komm.logic.Severity
import com.ucasoft.komm.logic.SlotRules
import com.ucasoft.komm.logic.SourceRef
import com.ucasoft.komm.logic.TypeInfo
import com.ucasoft.komm.logic.TypeRelations
import com.ucasoft.komm.logic.ValueSource
import com.ucasoft.komm.plugins.KOMMCastPlugin
import com.ucasoft.komm.plugins.exceptions.KOMMPluginsException
import com.ucasoft.komm.processor.exceptions.KOMMCastException
import com.ucasoft.komm.processor.exceptions.KOMMException
import com.ucasoft.komm.processor.extensions.getConfigValue
import com.ucasoft.komm.processor.finders.annotation.KOMMClassAnnotationFinder
import com.ucasoft.komm.processor.finders.annotation.KOMMPropertyAnnotationFinder

/**
 * KSP frontend of the mapping rules: describes the classes and the annotations to `komm-logic`,
 * then renders the planned value of every destination property as Kotlin code.
 */
class KOMMPropertyMapper(
    source: KSType,
    destination: KSType,
    private val direction: KOMMVisitor.Direction,
    private val config: KSAnnotation,
    private val plugins: List<KOMMCastPlugin>,
    private val imports: MutableMap<String, List<String>>,
    private val contextParameterName: String?
) {

    private val forClass = when (direction) {
        KOMMVisitor.Direction.From -> source
        KOMMVisitor.Direction.To -> destination
    }
    private val annotationOwner = when (direction) {
        KOMMVisitor.Direction.From -> destination.declaration
        KOMMVisitor.Direction.To -> source.declaration
    } as KSClassDeclaration
    private val propertyAnnotationFinder = KOMMPropertyAnnotationFinder(forClass)
    private val classAnnotationFinder = KOMMClassAnnotationFinder(forClass, annotationOwner)

    private val typeRelations = object : TypeRelations {

        override fun isAssignable(from: TypeInfo, to: TypeInfo) = to.ksType.isAssignableFrom(from.ksType)

        override fun findCast(from: TypeInfo, to: TypeInfo): Any? {
            val sourceType = from.ksType
            val destinationType = to.ksType
            val castPlugin = plugins.filter { it.forCast(sourceType, destinationType) }

            return when (castPlugin.count()) {
                0 -> null
                1 -> castPlugin.first()
                else -> throw KOMMPluginsException("There are more than one plugin for casting from $sourceType to $destinationType.")
            }
        }

        override fun embeddedClass(property: PropertyInfo): ClassInfo? {
            val embeddedType = (property.handle as KSPropertyDeclaration).type.resolve()
            if (embeddedType.declaration !is KSClassDeclaration) {
                return null
            }

            return getSourceInfo(embeddedType)
        }
    }

    private val planner = createPlanner(source, destination)

    /** `name = value` for every constructor property. */
    fun mapConstructorProperties() = planner.constructorSlots.mapNotNull(::map)

    /** `name = value` for every mutable property outside the constructor which has a source. */
    fun mapNoConstructorProperties() = planner.bodySlots.mapNotNull(::map)

    private fun createPlanner(source: KSType, destination: KSType): MappingPlanner {
        val destinationInfo = getDestinationInfo(destination.declaration as KSClassDeclaration)
        return MappingPlanner(
            MappingSpec(
                getSourceInfo(source),
                destinationInfo,
                destinationInfo.properties.associate { it.name to DestinationRules(it.handle as KSPropertyDeclaration) },
                classAnnotationFinder.getSuitedEmbeddedAnnotations().map { annotation ->
                    annotation.arguments.first { it.name?.asString() == MapEmbedded::name.name }.value.toString()
                },
                MappingConfig(
                    tryAutoCast = config.getConfigValue(MapConfiguration::tryAutoCast.name),
                    allowNotNullAssertion = config.getConfigValue(MapConfiguration::allowNotNullAssertion.name),
                    explicitAsFallback = config.getConfigValue(MapConfiguration::mapDefaultAsFallback.name)
                )
            ),
            typeRelations,
            ::fail
        )
    }

    private fun map(slot: PropertyInfo) = when (val value = planner.planSlot(slot)) {
        is ValueSource.Explicit -> "${slot.name} = ${mapResolver(value.handle as KSType, slot)}"
        is ValueSource.Convert -> {
            val converter = value.handle as KSType
            if (converter.isContextConverter)
                "${slot.name} = $converter(this, ${getRequiredContextParameterName()}).convert(${getSourceAccessName(value.inner)})"
            else
                "${slot.name} = $converter(this).convert(${getSourceAccessName(value.inner)})"
        }
        is ValueSource.NullSubstitute ->
            "${slot.name} = ${getSourceWithCast(slot, value.inner)} ?: ${mapResolver(value.handle as KSType, slot)}"
        is ValueSource.Direct, is ValueSource.Cast -> "${slot.name} = ${getSourceWithCast(slot, value)}"
        ValueSource.Skip, ValueSource.Unresolved -> null
    }

    private fun mapResolver(resolver: KSType, slot: PropertyInfo): String {
        val destination = if (slot.isCtorParam) "null" else "it"
        return if (resolver.isContextResolver) {
            "$resolver($destination, ${getRequiredContextParameterName()}).resolve()"
        } else {
            "$resolver($destination).resolve()"
        }
    }

    private val KSType?.isContextConverter
            get() = (this?.declaration as? KSClassDeclaration)?.let { isContext(it, KOMMContextConverter::class.qualifiedName!!) } ?: false

    private val KSType?.isContextResolver
            get() = (this?.declaration as? KSClassDeclaration)?.let { isContext(it, KOMMContextResolver::class.qualifiedName!!) } ?: false

    private fun isContext(
        declaration: KSClassDeclaration,
        superClassName: String
    ): Boolean {
        for (superTypeReference in declaration.superTypes) {
            val superType = superTypeReference.resolve()
            val superDeclaration = superType.declaration as? KSClassDeclaration ?: continue

            if (superDeclaration.qualifiedName?.asString() == superClassName) {
                return true
            }

            if (isContext(superDeclaration, superClassName)) {
                return true
            }
        }

        return false
    }

    private fun getRequiredContextParameterName(): String {
        val parameterName = contextParameterName
            ?: throw KOMMException("${KOMMMap::class.simpleName}.context is required when using context-aware @${MapConvert::class.simpleName} or @${MapDefault::class.simpleName}.")

        return if (config.getConfigValue<Boolean>(MapConfiguration::nullableContext.name)) {
            "$parameterName ?: throw IllegalArgumentException(\"KOMM context is required for context-aware mapping.\")"
        } else {
            parameterName
        }
    }

    private fun getMapNames(member: KSPropertyDeclaration): List<String> {
        val mapsFor = propertyAnnotationFinder.getSuitedNamedAnnotations(member)
        val result = mutableListOf(member.toString()).apply {
            addAll(mapsFor.map { it.arguments.first { it.name?.asString() == MapName::name.name }.value.toString() }
                .filter { it.isNotEmpty() }.toMutableList())
        }

        return result
    }

    private fun getMapName(member: KSPropertyDeclaration): String {
        val mapFrom = propertyAnnotationFinder.getSuitedNamedAnnotation(member)

        if (mapFrom != null) {
            val nameArgument = mapFrom.arguments.first { it.name?.asString() == MapName::name.name }
            val name = nameArgument.value.toString()
            if (name.isNotEmpty()) {
                return name
            }
        }

        return member.toString()
    }

    private fun getDestinationInfo(destination: KSClassDeclaration): ClassInfo {
        val parameters = destination.primaryConstructor?.parameters
        val properties = if (parameters == null) {
            emptyList()
        } else {
            destination.getAllProperties().map { property ->
                val parameter = parameters.firstOrNull { it.name == property.simpleName }
                PropertyInfo(
                    property.simpleName.asString(),
                    { getTypeInfo(property.type.resolve()) },
                    isCtorParam = parameter != null,
                    hasDefault = parameter?.hasDefault ?: false,
                    hasPublicSetter = parameter == null &&
                            !property.isPrivate() && property.setter != null && !property.setter!!.modifiers.contains(Modifier.PRIVATE),
                    declaresNullSubstitute = property.hasNullSubstitute,
                    handle = property
                )
            }.toList()
        }

        return ClassInfo(destination.name, properties, destination)
    }

    private fun getSourceInfo(source: KSType): ClassInfo {
        val sourceClass = source.declaration as KSClassDeclaration
        val properties = sourceClass.getAllProperties().map {
            PropertyInfo(
                it.simpleName.asString(),
                { getTypeInfo(it.type.resolve()) },
                aliases = getMapNames(it).drop(1),
                rules = if (direction == KOMMVisitor.Direction.To) PropertyRules(it) else null,
                declaresNullSubstitute = it.hasNullSubstitute,
                handle = it
            )
        }
        val functions = sourceClass.getAllFunctions().filter { it.parameters.isEmpty() }.map {
            PropertyInfo(
                it.toString().substring(3).lowercase(),
                { getTypeInfo(it.returnType!!.resolve()) },
                isGetter = true,
                handle = it
            )
        }

        return ClassInfo(sourceClass.name, (properties + functions).toList(), sourceClass)
    }

    private val KSClassDeclaration.name
        get() = qualifiedName?.asString() ?: simpleName.asString()

    private fun getTypeInfo(type: KSType) = TypeInfo(
        type.declaration.qualifiedName?.asString() ?: type.declaration.simpleName.asString(),
        type.toTypeName().isNullable,
        handle = type
    )

    private val TypeInfo.ksType: KSType
        get() {
            val type = handle as KSType
            return when {
                nullable && !type.isMarkedNullable -> type.makeNullable()
                !nullable && type.isMarkedNullable -> type.makeNotNullable()
                else -> type
            }
        }

    private fun getSourceWithCast(slot: PropertyInfo, value: ValueSource): String = when (value) {
        is ValueSource.Direct -> getSourceAccessName(value)
        is ValueSource.Cast -> when (val kind = value.kind) {
            is CastKind.Plugin -> (kind.handle as KOMMCastPlugin).cast(
                value.inner.ref.property.handle as KSDeclaration,
                getSourceAccessName(value.inner),
                kind.sourceType.ksType,
                slot.handle as KSPropertyDeclaration,
                slot.type.ksType
            )
            is CastKind.Function -> {
                kind.packageName?.let {
                    imports[it] = imports[it].orEmpty() + kind.name
                }
                "${getSourceAccessName(value.inner)}${if (kind.safeCall) "?." else "."}${kind.name}()"
            }
        }
        else -> throw KOMMException("There is no source property for ${slot.name}")
    }

    private fun getSourceAccessName(source: ValueSource.Direct) = getSourceAccessName(source.ref, source.access)

    private fun getSourceAccessName(source: SourceRef, access: Access = Access.Plain): String {
        val useSafeAccess = access == Access.Safe
        val assertNotNull = access == Access.AssertNotNull
        val propertyName = source.property.name
        val propertyAssertion = if (assertNotNull && source.property.type.nullable) "!!" else ""
        val embeddedProperty = source.embedded ?: return "$propertyName$propertyAssertion"
        val embeddedName = embeddedProperty.name
        val embeddedAccess = when {
            useSafeAccess && embeddedProperty.type.nullable -> "$embeddedName?"
            assertNotNull && embeddedProperty.type.nullable -> "$embeddedName!!"
            else -> embeddedName
        }

        return "$embeddedAccess.$propertyName$propertyAssertion"
    }

    private fun fail(diagnostic: Diagnostic) {
        if (diagnostic.severity != Severity.Error) {
            return
        }

        throw when (diagnostic) {
            is Diagnostic.DuplicateSourceName ->
                KOMMException("There are more than one property with the same name ${diagnostic.name} from source ${diagnostic.owner.simpleName}.")
            is Diagnostic.EmbeddedSourceMissing ->
                KOMMException("There is no embedded mapping source ${diagnostic.name} property from source ${diagnostic.owner.simpleName}.")
            is Diagnostic.EmbeddedSourceNotProperty ->
                KOMMException("Embedded mapping source ${diagnostic.name} from source ${diagnostic.owner.simpleName} is not a property.")
            is Diagnostic.EmbeddedSourceNotClass ->
                KOMMException("Embedded mapping source ${diagnostic.name} from source ${diagnostic.owner.simpleName} is not a class.")
            is Diagnostic.AmbiguousEmbeddedSource ->
                KOMMException(
                    "There are more than one embedded property with the same name ${diagnostic.name}: ${
                        diagnostic.candidates.joinToString { getSourceAccessName(it) }
                    }."
                )
            is Diagnostic.NoMapping -> {
                val destinationName = diagnostic.slot.name
                if (destinationName == diagnostic.sourceName) {
                    KOMMException("There is no mapping for $destinationName property! You can use @${MapDefault::class.simpleName} or name support annotations (e.g. @${MapName::class.simpleName} etc.).")
                } else {
                    KOMMException("There is no mapping for $destinationName property! It seems you specify bad name (${diagnostic.sourceName}) into name support annotation (e.g. @${MapName::class.simpleName} etc.).")
                }
            }
            is Diagnostic.AutoCastDisabled ->
                KOMMCastException("AutoCast is turned off! You have to use @${MapConvert::class.simpleName} annotation to cast (${diagnostic.slot.name}: ${diagnostic.slot.type.handle}) from (${getSourceAccessName(diagnostic.source)}: ${diagnostic.source.ref.property.type.handle}).")
            is Diagnostic.NotNullAssertionNotAllowed ->
                KOMMCastException("Auto Not-Null Assertion is not allowed! You have to use @${NullSubstitute::class.simpleName} annotation for ${diagnostic.slot.name} property.")
            is Diagnostic.NoSourceForRule ->
                KOMMException("There is no source property ${diagnostic.sourceName} for ${diagnostic.slot.name} property.")
            is Diagnostic.IgnoredWithoutDefault ->
                KOMMException("There is no default value for ignored ${diagnostic.slot.name} property.")
            is Diagnostic.RedundantNullSubstitute ->
                KOMMException("@${NullSubstitute::class.simpleName} is redundant for ${diagnostic.slot.name} property.")
        }
    }

    private val KSPropertyDeclaration.hasNullSubstitute
        get() = annotations.any { it.shortName.asString() == NullSubstitute::class.simpleName }

    /** Annotations of a destination property. They are read only when the planner asks, in the order it asks. */
    private inner class DestinationRules(private val destination: KSPropertyDeclaration) : SlotRules {

        override val explicit: Any? by lazy {
            propertyAnnotationFinder.findResolver(destination)
                ?: classAnnotationFinder.findTargetDefaultResolver(destination)
        }

        override val sourceName: String by lazy { getMapName(destination) }

        override val member = if (direction == KOMMVisitor.Direction.From) PropertyRules(destination) else null
    }

    /** Annotations about the source value: on the destination property (map from) or on the source property (map to). */
    private inner class PropertyRules(private val property: KSPropertyDeclaration) : MemberRules {

        override val converter: Any? by lazy { propertyAnnotationFinder.findConverter(property) }

        override val castFunction by lazy {
            propertyAnnotationFinder.findFunction(property)?.let { CastFunction(it.first, it.second) }
        }

        override val nullSubstitute: Any? by lazy { propertyAnnotationFinder.findSubstituteResolver(property) }
    }
}
