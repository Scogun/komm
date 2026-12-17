package com.ucasoft.komm.compiler

import com.ucasoft.komm.compiler.plugins.MapperSource
import com.ucasoft.komm.compiler.plugins.SourceProperty
import com.ucasoft.komm.logic.ClassInfo
import com.ucasoft.komm.logic.PropertyInfo
import com.ucasoft.komm.logic.TypeInfo
import com.ucasoft.komm.logic.TypeRelations
import org.jetbrains.kotlin.backend.common.extensions.IrPluginContext
import org.jetbrains.kotlin.descriptors.ClassKind
import org.jetbrains.kotlin.descriptors.DescriptorVisibilities
import org.jetbrains.kotlin.descriptors.DescriptorVisibility
import org.jetbrains.kotlin.descriptors.Modality
import org.jetbrains.kotlin.ir.declarations.IrClass
import org.jetbrains.kotlin.ir.declarations.IrConstructor
import org.jetbrains.kotlin.ir.declarations.IrDeclarationWithVisibility
import org.jetbrains.kotlin.ir.declarations.IrFile
import org.jetbrains.kotlin.ir.declarations.IrParameterKind
import org.jetbrains.kotlin.ir.declarations.IrSimpleFunction
import org.jetbrains.kotlin.ir.symbols.IrClassSymbol
import org.jetbrains.kotlin.ir.symbols.IrTypeParameterSymbol
import org.jetbrains.kotlin.ir.types.IrSimpleType
import org.jetbrains.kotlin.ir.types.IrType
import org.jetbrains.kotlin.ir.types.IrTypeSystemContextImpl
import org.jetbrains.kotlin.ir.types.classFqName
import org.jetbrains.kotlin.ir.types.classOrNull
import org.jetbrains.kotlin.ir.types.isMarkedNullable
import org.jetbrains.kotlin.ir.types.makeNotNull
import org.jetbrains.kotlin.ir.types.makeNullable
import org.jetbrains.kotlin.ir.types.removeAnnotations
import org.jetbrains.kotlin.ir.types.typeOrNull
import org.jetbrains.kotlin.ir.util.classId
import org.jetbrains.kotlin.ir.util.constructors
import org.jetbrains.kotlin.ir.util.fileOrNull
import org.jetbrains.kotlin.ir.util.functions
import org.jetbrains.kotlin.ir.util.hasAnnotation
import org.jetbrains.kotlin.ir.util.isFromJava
import org.jetbrains.kotlin.ir.util.isSubtypeOf
import org.jetbrains.kotlin.ir.util.primaryConstructor
import org.jetbrains.kotlin.ir.util.properties
import org.jetbrains.kotlin.ir.util.render
import org.jetbrains.kotlin.ir.util.substitute
import org.jetbrains.kotlin.name.StandardClassIds

/**
 * Describes IR classes to `komm-logic` for a mapper declared in [file]. The classes are recorded as used by the file,
 * so that an incremental compilation compiles the mapper again when they change. Handles:
 * - [TypeInfo.handle] is the [IrType];
 * - a source [PropertyInfo.handle] is the getter ([IrSimpleFunction]), or the [SourceProperty] of a plugin;
 * - a destination [PropertyInfo.handle] is the constructor parameter or the setter;
 * - a destination [ClassInfo.handle] is the [IrConstructor].
 */
internal class IrClasses(private val context: IrPluginContext, private val file: IrFile) : TypeRelations {

    private val typeSystem = IrTypeSystemContextImpl(context.irBuiltIns)

    val TypeInfo.irType: IrType
        get() {
            val type = handle as IrType
            return when {
                nullable && !type.isMarkedNullable() -> type.makeNullable()
                !nullable && type.isMarkedNullable() -> type.makeNotNull()
                else -> type
            }
        }

    fun isSubtype(type: IrType, superType: IrType) = type.isSubtypeOf(superType, typeSystem)

    override fun isAssignable(from: TypeInfo, to: TypeInfo) = isSubtype(from.irType, to.irType)

    override fun embeddedClass(property: PropertyInfo) = getSourceInfo(property.type.irType)

    /** A Java type of unknown nullability is taken as not null, as Kotlin lets it be used. */
    fun isNullable(type: IrType) =
        type.isMarkedNullable() && !type.hasAnnotation(StandardClassIds.Annotations.FlexibleNullability)

    /** The type as Kotlin lets it be used: not null, when it is a Java type of unknown nullability. */
    fun withoutFlexibleNullability(type: IrType) =
        if (!type.hasAnnotation(StandardClassIds.Annotations.FlexibleNullability)) {
            type
        } else {
            type.makeNotNull().removeAnnotations { it.type.classFqName == FLEXIBLE_NULLABILITY }
        }

    /** An incremental compilation compiles the file of the mapper again when the class changes. */
    fun recordUse(irClass: IrClass) = context.recordLookup(irClass, file)

    /** Readable properties of the class. For a Java class its getters are properties too. */
    fun getSourceInfo(type: IrType): ClassInfo? {
        val irClass = type.classOrNull?.owner ?: return null
        recordUse(irClass)
        val typeArguments = getTypeArguments(irClass, type)
        val properties = irClass.properties.mapNotNull { property ->
            val getter = property.getter?.takeIf { it.isAccessibleMember() } ?: return@mapNotNull null
            PropertyInfo(
                property.name.asString(),
                { getTypeInfo(getter.returnType.substitute(typeArguments)) },
                handle = getter
            )
        }
        val getters = if (!irClass.isFromJava()) emptySequence() else irClass.functions.mapNotNull { function ->
            val name = function.takeIf { it.isAccessibleMember() }?.name?.asString()?.let(::getJavaPropertyName)
                ?: return@mapNotNull null
            PropertyInfo(
                name,
                { getTypeInfo(function.returnType.substitute(typeArguments)) },
                isGetter = true,
                handle = function
            )
        }

        return ClassInfo(irClass.fqName, (properties + getters).toList(), irClass)
    }

    /** The properties which a plugin reads from its source. */
    fun getSourceInfo(source: MapperSource): ClassInfo {
        source.dependsOn.forEach(::recordUse)
        return ClassInfo(source.name, source.properties.map { PropertyInfo(it.name, { getTypeInfo(it.type) }, handle = it) })
    }

    /** Constructor parameters and mutable properties of the class, or null when it has no usable constructor. */
    fun getDestinationInfo(type: IrType): ClassInfo? {
        val irClass = type.classOrNull?.owner?.takeIf { it.canBeConstructed() } ?: return null
        recordUse(irClass)
        val constructor = (irClass.primaryConstructor ?: irClass.constructors.singleOrNull())
            ?.takeIf { it.visibility.isAccessible(irClass) }
            ?: return null
        val typeArguments = getTypeArguments(irClass, type)
        val parameters = constructor.parameters.filter { it.kind == IrParameterKind.Regular }.map {
            PropertyInfo(
                it.name.asString(),
                { getTypeInfo(it.type.substitute(typeArguments)) },
                isCtorParam = true,
                hasDefault = it.defaultValue != null,
                handle = it
            )
        }
        val parameterNames = parameters.map { it.name }.toSet()
        val properties = irClass.properties.mapNotNull { property ->
            val setter = property.setter?.takeIf { it.isAccessibleMember(regularParameters = 1) } ?: return@mapNotNull null
            val name = property.name.asString()
            if (name in parameterNames) {
                return@mapNotNull null
            }
            PropertyInfo(
                name,
                { getTypeInfo(setter.parameters.last().type.substitute(typeArguments)) },
                hasPublicSetter = true,
                handle = setter
            )
        }

        return ClassInfo(irClass.fqName, parameters + properties, constructor)
    }

    private fun getTypeInfo(type: IrType): TypeInfo = TypeInfo(
        type.classFqName?.asString() ?: type.render(),
        isNullable(type),
        (type as? IrSimpleType)?.arguments.orEmpty().mapNotNull { it.typeOrNull }.map(::getTypeInfo),
        type
    )

    fun getTypeArguments(irClass: IrClass, type: IrType): Map<IrTypeParameterSymbol, IrType> {
        val arguments = (type as? IrSimpleType)?.arguments ?: return emptyMap()
        return irClass.typeParameters.zip(arguments)
            .mapNotNull { (parameter, argument) -> argument.typeOrNull?.let { parameter.symbol to it } }
            .toMap()
    }

    /** The type as its super type, whose class is the one to find: `Iterable<Int>` which `Set<Int>` is. */
    fun findSuperType(type: IrType, isFound: (IrClassSymbol) -> Boolean): IrSimpleType? {
        val irClass = type.classOrNull?.owner ?: return null
        if (isFound(irClass.symbol)) {
            return type as? IrSimpleType
        }
        val typeArguments = getTypeArguments(irClass, type)

        return irClass.superTypes.firstNotNullOfOrNull { findSuperType(it.substitute(typeArguments), isFound) }
    }

    private fun IrClass.canBeConstructed() =
        kind == ClassKind.CLASS && !isInner && modality != Modality.ABSTRACT && modality != Modality.SEALED

    /** A member which is read as `receiver.member` (or `receiver.member()`) from the module being compiled. */
    private fun IrSimpleFunction.isAccessibleMember(regularParameters: Int = 0) =
        visibility.isAccessible(this) &&
                parameters.count { it.kind == IrParameterKind.Regular } == regularParameters &&
                parameters.none { it.kind == IrParameterKind.ExtensionReceiver || it.kind == IrParameterKind.Context }

    private fun DescriptorVisibility.isAccessible(declaration: IrDeclarationWithVisibility) =
        this == DescriptorVisibilities.PUBLIC ||
                (this == DescriptorVisibilities.INTERNAL && declaration.fileOrNull != null)

    private val IrClass.fqName
        get() = classId?.asSingleFqName()?.asString() ?: name.asString()

    private companion object {
        val FLEXIBLE_NULLABILITY = StandardClassIds.Annotations.FlexibleNullability.asSingleFqName()
    }

    /** `getName` -> `name`, `getURL` -> `url`, `getURLText` -> `urlText`, as Kotlin sees Java getters. */
    private fun getJavaPropertyName(functionName: String): String? {
        if (functionName.length <= 3 || !functionName.startsWith("get") || !functionName[3].isUpperCase()) {
            return null
        }
        val name = functionName.substring(3)
        val upperCasePrefix = name.takeWhile { it.isUpperCase() }.length
        val lowerCaseCount = when {
            upperCasePrefix == name.length -> upperCasePrefix
            upperCasePrefix > 1 -> upperCasePrefix - 1
            else -> 1
        }

        return name.substring(0, lowerCaseCount).lowercase() + name.substring(lowerCaseCount)
    }
}
