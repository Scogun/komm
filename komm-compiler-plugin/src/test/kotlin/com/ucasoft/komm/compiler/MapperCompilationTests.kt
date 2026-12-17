package com.ucasoft.komm.compiler

import com.tschuchort.compiletesting.JvmCompilationResult
import com.tschuchort.compiletesting.KotlinCompilation
import com.tschuchort.compiletesting.PluginOption
import com.tschuchort.compiletesting.SourceFile
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.io.TempDir
import java.io.File

abstract class MapperCompilationTests {

    @TempDir
    private lateinit var tempDir: File

    /** Compiles the [source] (file `Test.kt`, package `test`) with the KOMM compiler plugin. */
    protected fun compile(source: String, dump: Boolean = false, vararg others: SourceFile): JvmCompilationResult =
        KotlinCompilation().apply {
            sources = listOf(SourceFile.kotlin("Test.kt", "package test\n\nimport com.ucasoft.komm.dsl.mapper\n\n$source")) + others
            compilerPluginRegistrars = listOf(KommCompilerPluginRegistrar())
            commandLineProcessors = listOf(KommCommandLineProcessor())
            if (dump) {
                pluginOptions = listOf(PluginOption(PLUGIN_ID, "dump", "true"))
            }
            inheritClassPath = true
            // The compiler checks that the generated IR is well-formed.
            kotlincArguments = listOf("-Xverify-ir=error", "-Xverify-ir-visibility")
            workingDir = tempDir
        }.compile()

    /** Compiles the [source] and returns the result of its `run()` function. */
    protected fun run(source: String, vararg others: SourceFile): Any? {
        val result = compile(source, false, *others)
        result.exitCode.shouldBe(KotlinCompilation.ExitCode.OK)
        return result.classLoader.loadClass("test.TestKt").getMethod("run").invoke(null)
    }

    /** Compiles the [source] and checks that it fails with the [message] at the [line] of the source. */
    protected fun fails(source: String, message: String, line: String? = null) {
        val result = compile(source)
        result.exitCode.shouldBe(KotlinCompilation.ExitCode.COMPILATION_ERROR)
        result.messages.shouldContain("KOMM: $message")
        if (line != null) {
            val number = source.lines().indexOfFirst { it.contains(line) } + 5
            result.messages.shouldContain("Test.kt:$number:")
        }
    }
}
