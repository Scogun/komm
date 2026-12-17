package com.ucasoft.komm.compiler

import com.ucasoft.komm.compiler.plugins.KommSourcePlugin
import com.ucasoft.komm.compiler.plugins.MapperSource
import com.ucasoft.komm.compiler.plugins.MapperSourceException
import com.ucasoft.komm.logic.MappingConfig
import com.ucasoft.komm.logic.MappingSpec
import com.ucasoft.komm.logic.Severity
import com.ucasoft.komm.logic.TypeInfo
import com.ucasoft.komm.logic.TypeRelations
import com.ucasoft.komm.logic.describe
import com.ucasoft.komm.logic.plan
import org.jetbrains.kotlin.backend.common.IrElementTransformerVoidWithContext
import org.jetbrains.kotlin.backend.common.extensions.IrPluginContext
import org.jetbrains.kotlin.cli.common.messages.MessageCollector
import org.jetbrains.kotlin.ir.declarations.IrDeclarationParent
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrConst
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrFunctionExpression

/** Replaces every `mapper { }` call with the mapping function it declares. */
internal class MapperCallTransformer(
    private val context: IrPluginContext,
    private val messageCollector: MessageCollector,
    private val dump: Boolean,
    private val plugins: List<KommSourcePlugin>
) : IrElementTransformerVoidWithContext() {

    override fun visitCall(expression: IrCall): IrExpression {
        val call = super.visitCall(expression)
        if (call !is IrCall) {
            return call
        }
        val parent = currentDeclarationParent ?: currentFile
        if (call.symbol.owner.isMapperFunction()) {
            return generate(call, parent, null) ?: call
        }
        val source = try {
            plugins.firstNotNullOfOrNull { it.getSource(call, context) } ?: return call
        } catch (exception: MapperSourceException) {
            Reporter(messageCollector, currentFile).error(call, exception.message ?: "The mapper can not be built.")
            return call
        }

        return generate(call, parent, source) ?: call
    }

    /** The [pluginSource] is the source of a mapper declared with a function of a plugin. */
    private fun generate(call: IrCall, parent: IrDeclarationParent, pluginSource: MapperSource?): IrExpression? {
        val file = currentFile
        val reporter = Reporter(messageCollector, file)
        val classes = IrClasses(context, file)
        val sourceType = pluginSource?.parameterType ?: call.typeArguments[0]!!
        val destinationType = pluginSource?.destinationType ?: call.typeArguments[1]!!
        val contextType = if (pluginSource != null) pluginSource.contextType else call.typeArguments.getOrNull(2)

        val tryAutoCast = getOption(call, "tryAutoCast", true, reporter)
        val allowNotNullAssertion = getOption(call, "allowNotNullAssertion", false, reporter)
        val rules = when (val block = call.getArgument("block")) {
            null -> MapperRules()
            is IrFunctionExpression -> MapperRulesReader(reporter).read(block)
            else -> {
                reporter.error(block, "The rules of a mapper have to be written in place: mapper { ... }.")
                return null
            }
        }
        val source = if (pluginSource != null) classes.getSourceInfo(pluginSource) else classes.getSourceInfo(sourceType)
        if (source == null) {
            reporter.error(call, "The source of a mapper has to be a class.")
        }
        val destination = classes.getDestinationInfo(destinationType)
        if (destination == null) {
            reporter.error(call, "The destination of a mapper has to be a class which can be created with an accessible constructor.")
        }
        if (source == null || destination == null || tryAutoCast == null || allowNotNullAssertion == null) {
            return null
        }

        val used = UsedFunctionsReader(context, classes, reporter, contextType).read(rules.used)
        val conversions = Conversions(context, classes, file, allowNotNullAssertion, used)
        val types = object : TypeRelations by classes {

            override fun findDeclaredCast(from: TypeInfo, to: TypeInfo) =
                with(classes) { conversions.findDeclared(from.irType, to.irType) }

            override fun findCast(from: TypeInfo, to: TypeInfo) =
                with(classes) { conversions.findBuiltIn(from.irType, to.irType) }
        }
        val plan = plan(
            MappingSpec(
                source,
                destination,
                rules.overrides,
                rules.embedded,
                MappingConfig(
                    tryAutoCast = tryAutoCast,
                    allowNotNullAssertion = allowNotNullAssertion,
                    useConstructorDefaults = true,
                    strictOverrides = true
                )
            ),
            types
        )

        val slots = plan.slots.map { it.slot.name }.toSet()
        rules.overrides.keys.filterNot { it in slots }.forEach {
            reporter.error(
                rules.elements.getValue(it),
                "'$it' is not a constructor parameter or a mutable property of ${destination.simpleName}."
            )
        }
        plan.diagnostics.forEach {
            val element = it.slot?.let { slot -> rules.elements[slot.name] } ?: call
            val message = it.getMessage(source, destination)
            if (it.severity == Severity.Error) reporter.error(element, message) else reporter.warning(element, message)
        }
        if (dump) {
            reporter.info(
                call,
                "mapper ${source.simpleName} -> ${destination.simpleName}\n${plan.describe().prependIndent("  ")}"
            )
        }
        val builder = MapperFunctionBuilder(context, classes, conversions, rules, call, sourceType, destinationType, contextType)
        builder.prepare(plan, destination).forEach { reporter.error(rules.elements[it.first.name] ?: call, it.second) }
        if (reporter.hasErrors) {
            return null
        }
        (used - builder.usedFunctions).forEach { reporter.warning(it.handle, "${it.name} of use(...) converts nothing.") }

        return builder.build(plan, destination, parent)
    }

    private fun getOption(call: IrCall, name: String, default: Boolean, reporter: Reporter): Boolean? {
        val argument = call.getArgument(name) ?: return default
        ((argument as? IrConst)?.value as? Boolean)?.let { return it }
        reporter.error(argument, "'$name' has to be a constant: true or false.")
        return null
    }
}
