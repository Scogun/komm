package com.ucasoft.komm.processor

import com.google.devtools.ksp.ApiFeatures
import com.google.devtools.ksp.processing.*
import com.google.devtools.ksp.symbol.*
import com.google.devtools.ksp.validate
import com.squareup.kotlinpoet.FileSpec
import com.squareup.kotlinpoet.FunSpec
import com.squareup.kotlinpoet.ksp.writeTo
import com.ucasoft.komm.annotations.KOMMMap
import com.ucasoft.komm.plugins.KOMMCastPlugin
import com.ucasoft.komm.plugins.KOMMPlugin
import com.ucasoft.komm.plugins.KOMMTypePlugin
import io.github.classgraph.ClassGraph
import kotlin.reflect.KClass

class KOMMSymbolProcessor(
    private val codeGenerator: CodeGenerator,
    override val apiFeatures: ApiFeatures,
    private val logger: KSPLogger,
    private val options: Map<String, String>
) : SymbolProcessor {

    override fun process(resolver: Resolver): List<KSAnnotated> {

        val symbols =
            resolver.getSymbolsWithAnnotation(KOMMMap::class.qualifiedName!!).filterIsInstance<KSClassDeclaration>()
                .toList()

        if (symbols.isEmpty()) {
            return emptyList()
        }

        val plugins = loadPlugins()

        symbols.groupBy { it.packageName }.forEach { (packageName, classDeclarations) ->
            val functions = mutableListOf<FunSpec>()
            val imports = mutableMapOf<String, List<String>>()

            classDeclarations.forEach {
                it.accept(KOMMVisitor(functions, imports, plugins), Unit)
            }

            val file = FileSpec
                .builder(packageName.asString(), "MappingExtensions")
                .apply {
                    imports.forEach { addImport(it.key, it.value) }
                    functions.forEach { this.addFunction(it) }
                }
                .build()

            file.writeTo(codeGenerator, true, classDeclarations.mapNotNull { it.containingFile })
        }

        return symbols.filterNot { it.validate(apiFeatures = apiFeatures) }
    }

    private fun loadPlugins(): Map<KClass<out KOMMPlugin>, List<Class<*>>> {
        ClassGraph().enableClasspath().enableClassInfo().scan().use {

            val pluginInterfaceName = KOMMPlugin::class.java.name
            val typePluginName = KOMMTypePlugin::class.java.name
            val castPluginName = KOMMCastPlugin::class.java.name

            return it.allClasses
                .filter { !it.isAbstract && it.implementsInterface(pluginInterfaceName) }
                .groupBy(
                    keySelector = {
                        when {
                            it.implementsInterface(typePluginName) -> KOMMTypePlugin::class
                            it.implementsInterface(castPluginName) -> KOMMCastPlugin::class
                            else -> KOMMPlugin::class
                        }
                    },
                    valueTransform = { Class.forName(it.name) }
                )
        }
    }
}
