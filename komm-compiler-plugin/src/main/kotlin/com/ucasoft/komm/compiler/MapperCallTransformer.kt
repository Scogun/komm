package com.ucasoft.komm.compiler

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
    private val dump: Boolean
) : IrElementTransformerVoidWithContext() {

    override fun visitCall(expression: IrCall): IrExpression {
        val call = super.visitCall(expression)
        if (call !is IrCall || !call.symbol.owner.isMapperFunction()) {
            return call
        }

        return generate(call, currentDeclarationParent ?: currentFile) ?: call
    }

    private fun generate(call: IrCall, parent: IrDeclarationParent): IrExpression? {
        val file = currentFile
        val reporter = Reporter(messageCollector, file)
        val classes = IrClasses(context, file)
        val sourceType = call.typeArguments[0]!!
        val destinationType = call.typeArguments[1]!!
        val contextType = call.typeArguments.getOrNull(2)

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
        val source = classes.getSourceInfo(sourceType)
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

        val conversions = Conversions(context, classes, file, allowNotNullAssertion)
        val types = object : TypeRelations by classes {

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

        return builder.build(plan, destination, parent)
    }

    private fun getOption(call: IrCall, name: String, default: Boolean, reporter: Reporter): Boolean? {
        val argument = call.getArgument(name) ?: return default
        ((argument as? IrConst)?.value as? Boolean)?.let { return it }
        reporter.error(argument, "'$name' has to be a constant: true or false.")
        return null
    }
}
