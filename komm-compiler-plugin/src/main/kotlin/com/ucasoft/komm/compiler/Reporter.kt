package com.ucasoft.komm.compiler

import org.jetbrains.kotlin.cli.common.messages.CompilerMessageLocation
import org.jetbrains.kotlin.cli.common.messages.CompilerMessageSeverity
import org.jetbrains.kotlin.cli.common.messages.MessageCollector
import org.jetbrains.kotlin.ir.IrElement
import org.jetbrains.kotlin.ir.declarations.IrFile

/** Reports messages at the line of a DSL element. */
internal class Reporter(private val messageCollector: MessageCollector, private val file: IrFile) {

    var hasErrors = false
        private set

    fun error(element: IrElement, message: String) {
        hasErrors = true
        report(CompilerMessageSeverity.ERROR, element, message)
    }

    fun warning(element: IrElement, message: String) = report(CompilerMessageSeverity.WARNING, element, message)

    fun info(element: IrElement, message: String) = report(CompilerMessageSeverity.INFO, element, message)

    private fun report(severity: CompilerMessageSeverity, element: IrElement, message: String) =
        messageCollector.report(severity, "KOMM: $message", getLocation(element))

    private fun getLocation(element: IrElement): CompilerMessageLocation? {
        val entry = file.fileEntry
        if (element.startOffset < 0) {
            return CompilerMessageLocation.create(entry.name)
        }

        return CompilerMessageLocation.create(
            entry.name,
            entry.getLineNumber(element.startOffset) + 1,
            entry.getColumnNumber(element.startOffset) + 1,
            null
        )
    }
}
