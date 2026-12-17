package com.ucasoft.komm.compiler.exposed

import com.tschuchort.compiletesting.JvmCompilationResult
import com.tschuchort.compiletesting.KotlinCompilation
import com.tschuchort.compiletesting.SourceFile
import com.ucasoft.komm.compiler.KommCommandLineProcessor
import com.ucasoft.komm.compiler.KommCompilerPluginRegistrar
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

internal class ExposedSourcePluginTests {

    @TempDir
    private lateinit var tempDir: File

    private val tables = """
        enum class Role { USER, ADMIN }

        object Users : Table() {
            val id = integer("id")
            val userName = varchar("name", 50)
            val age = integer("age").nullable()
            val score = long("score")
            val role = enumeration("role", Role::class)
            val tags = varchar("tags", 100)
            val firstName = varchar("first", 50)
            val lastName = varchar("last", 50)
        }

        fun row(age: Int?) = ResultRow.createAndFillValues(
            mapOf(
                Users.id to 1, Users.userName to "user", Users.age to age, Users.score to 5L, Users.role to Role.ADMIN,
                Users.tags to "a;b", Users.firstName to "John", Users.lastName to "Doe"
            )
        )
    """

    @Test
    fun mapsRowOfTable() {
        run(
            """
            $tables
            enum class Access { USER, ADMIN, GUEST }
            data class User(
                val id: Int,
                val name: String,
                val age: Int,
                val score: String,
                val role: Access,
                val tags: List<String>,
                val fullName: String,
                val note: String = "none"
            )

            val toUser = rowMapper<Users, User> {
                User::name from Users::userName
                User::age ifNull { -1 }
                User::tags delimiter ";"
                User::fullName from { "${'$'}{it[Users.firstName]} ${'$'}{it[Users.lastName]}" }
            }

            fun run() = listOf(row(30), row(null)).map(toUser).joinToString("\n")
            """
        ).shouldBe(
            """
            User(id=1, name=user, age=30, score=5, role=ADMIN, tags=[a, b], fullName=John Doe, note=none)
            User(id=1, name=user, age=-1, score=5, role=ADMIN, tags=[a, b], fullName=John Doe, note=none)
            """.trimIndent()
        )
    }

    @Test
    fun mapsReadmeExample() {
        run(
            """
            object SourceObject: Table() {
                val id = integer("id").autoIncrement()
                val userName = varchar("name", 255)
                val age = integer("age").nullable()

                override val primaryKey = PrimaryKey(id)
            }

            data class DestinationObject(
                val id: Int,
                val name: String,
                val age: Int
            )

            val toDestinationObject = rowMapper<SourceObject, DestinationObject> {
                DestinationObject::name from SourceObject::userName
                DestinationObject::age ifNull { 18 }
            }

            fun run() = toDestinationObject(
                ResultRow.createAndFillValues(mapOf(SourceObject.id to 1, SourceObject.userName to "user", SourceObject.age to null))
            )
            """
        ).toString().shouldBe("DestinationObject(id=1, name=user, age=18)")
    }

    @Test
    fun mapsRowWithContextAndInheritedColumns() {
        run(
            """
            import org.jetbrains.exposed.v1.core.dao.id.EntityID
            import org.jetbrains.exposed.v1.core.dao.id.IntIdTable

            object Accounts : IntIdTable() {
                val title = varchar("title", 50)
                val ownerId = integer("owner").nullable()
            }
            data class Account(val id: Int, val title: String, val ownerId: Int?) {
                var owner: String = ""
            }
            class Owners(val names: Map<Int, String>)

            val toAccount = rowMapper<Accounts, Account, Owners> {
                Account::id from { it[Accounts.id].value }
                Account::owner from { names[it[Accounts.ownerId]] ?: "nobody" }
            }

            fun run(): String {
                val row = ResultRow.createAndFillValues(
                    mapOf(Accounts.id to EntityID(7, Accounts), Accounts.title to "main", Accounts.ownerId to 2)
                )
                return toAccount(row, Owners(mapOf(2 to "John"))).let { "${'$'}it ${'$'}{it.owner}" }
            }
            """
        ).shouldBe("Account(id=7, title=main, ownerId=2) John")
    }

    @Test
    fun reportsProblemsOfRowMapper() {
        val result = compile(
            """
            $tables
            class Accounts : Table() {
                val id = integer("id")
            }
            data class User(val id: Long, val name: String, val age: Int, val tableName: String)
            data class Account(val id: Int)

            val toUser = rowMapper<Users, User>()
            val toAccount = rowMapper<Accounts, Account>()
            """
        )

        result.exitCode.shouldBe(KotlinCompilation.ExitCode.COMPILATION_ERROR)
        result.messages.shouldContain("KOMM: There is no source for 'name': Users has no property 'name'. Add a rule: User::name from { ... }.")
        result.messages.shouldContain("KOMM: 'age' can be null, but 'age' can not.")
        result.messages.shouldContain("KOMM: There is no source for 'tableName': Users has no property 'tableName'.")
        result.messages.shouldContain("KOMM: The table of a row mapper has to be an object.")
    }

    private fun compile(source: String): JvmCompilationResult = KotlinCompilation().apply {
        sources = listOf(
            SourceFile.kotlin(
                "Test.kt",
                """
                package test

                import com.ucasoft.komm.dsl.exposed.rowMapper
                import org.jetbrains.exposed.v1.core.ResultRow
                import org.jetbrains.exposed.v1.core.Table
                $source
                """
            )
        )
        compilerPluginRegistrars = listOf(KommCompilerPluginRegistrar())
        commandLineProcessors = listOf(KommCommandLineProcessor())
        inheritClassPath = true
        // The compiler checks that the generated IR is well-formed.
        kotlincArguments = listOf("-Xverify-ir=error", "-Xverify-ir-visibility")
        workingDir = tempDir
    }.compile()

    private fun run(source: String): Any? {
        val result = compile(source)
        result.exitCode.shouldBe(KotlinCompilation.ExitCode.OK)
        return result.classLoader.loadClass("test.TestKt").getMethod("run").invoke(null)
    }
}
