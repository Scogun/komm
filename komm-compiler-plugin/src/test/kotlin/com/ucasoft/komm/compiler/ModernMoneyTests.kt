package com.ucasoft.komm.compiler

import KOMMProcessorProvider
import com.tschuchort.compiletesting.KotlinCompilation
import com.tschuchort.compiletesting.SourceFile
import com.tschuchort.compiletesting.configureKsp
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * Acceptance test: the `Transaction` mappings of ModernMoney (from the database and from an import)
 * written with the builder DSL give the same results as the annotation based ones.
 */
internal class ModernMoneyTests {

    @TempDir
    private lateinit var tempDir: File

    @Test
    fun builderMappingsEqualAnnotationMappings() {
        val result = KotlinCompilation().apply {
            sources = listOf("Sources.kt", "Transaction.kt", "TransactionMappers.kt").map(::resource) +
                    SourceFile.kotlin("Run.kt", RUN)
            configureKsp {
                symbolProcessorProviders.add(KOMMProcessorProvider())
            }
            compilerPluginRegistrars = listOf(KommCompilerPluginRegistrar())
            commandLineProcessors = listOf(KommCommandLineProcessor())
            inheritClassPath = true
            kotlincArguments = listOf("-Xverify-ir=error", "-Xverify-ir-visibility")
            workingDir = tempDir
        }.compile()

        result.exitCode.shouldBe(KotlinCompilation.ExitCode.OK)
        val output = result.classLoader.loadClass("modernmoney.RunKt").getMethod("run").invoke(null) as List<*>

        output.size.shouldBe(8)
        output.forEach {
            val (annotations, builder) = it as Pair<*, *>
            builder.shouldBe(annotations)
        }
        output.first().toString().shouldContain("expenseAccount=Account(id=1, name=Cash)")
        output.last().toString().shouldContain("expenseAmount=10.13")
    }

    private fun resource(name: String) = SourceFile.kotlin(
        name,
        javaClass.getResource("/modernmoney/$name")!!.readText()
    )

    private companion object {

        const val RUN = """
package modernmoney

import kotlin.time.Instant

private val usd = Currency("US Dollar", "USD", "${'$'}")
private val eur = Currency("Euro", "EUR", "€")
private val accounts = listOf(Account(1, "Cash"), Account(2, "Card"))
private val accountCurrencies = listOf(
    AccountCurrencyWithCurrency(DbAccountCurrency(10, 1, "USD"), usd),
    AccountCurrencyWithCurrency(DbAccountCurrency(20, 2, "EUR"), eur)
)
private val categories = listOf(Category(100, "Food"), Category(200, "Salary"))
private val payees = listOf(Payee(1000, "Shop"))

private val dbContext = TransactionMapContext(
    accounts.associateBy { it.id },
    accountCurrencies.map { it.toAccountCurrency() }.associateBy { it.id },
    categories.associateBy { it.id },
    payees.associateBy { it.id }
)

private val importContext = ImportTransactionMapContext(
    listOf(ImportAccountCurrency("a", "1", "USD "), ImportAccountCurrency("b", "2", "EUR")),
    accountCurrencies,
    categories,
    payees
)

private val dbTransactions = listOf(
    DbTransaction(1, Instant.fromEpochMilliseconds(1000), 10, 12.5, null, null, 1000, "USD", 12.5, 100, 7, "expense"),
    DbTransaction(2, Instant.fromEpochMilliseconds(2000), null, null, 20, 99.0, null, null, null, 200, null, null),
    DbTransaction(3, Instant.fromEpochMilliseconds(3000), 10, 5.0, 20, 4.5),
    DbTransaction(4, Instant.fromEpochMilliseconds(4000), 30, 1.0, null, null, 3000, null, null, 300)
)

private val importTransactions = listOf(
    ImportTransaction(1000, ImportAccountAmount("a", 12.499), null, "1000", ImportPayeeAmount("USD", 12.499), "100", "expense"),
    ImportTransaction(2000, null, ImportAccountAmount("b", 99.0), null, null, "200", null),
    ImportTransaction(3000, ImportAccountAmount("a", 5.005), ImportAccountAmount("b", 4.5), "3000", null, "300", null),
    ImportTransaction(4000, ImportAccountAmount("c", 10.126), null, null, null, null, "unknown currency")
)

fun run(): List<Pair<Any, Any>> =
    dbTransactions.map { it.toTransaction(dbContext) to dbToTransaction(it, dbContext) } +
        importTransactions.map { it.toTransaction(importContext) to importToTransaction(it, importContext) } 
"""
    }
}
