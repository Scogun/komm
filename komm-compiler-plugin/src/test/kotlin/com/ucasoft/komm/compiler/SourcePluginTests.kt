package com.ucasoft.komm.compiler

import com.tschuchort.compiletesting.KotlinCompilation
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test

/** A mapper which is declared with a function of a plugin: see `CsvSourcePlugin`. */
internal class SourcePluginTests : MapperCompilationTests() {

    private val dsl = """
        import com.ucasoft.komm.dsl.RulesBuilder

        fun <H, D> csvMapper(
            tryAutoCast: Boolean = true,
            allowNotNullAssertion: Boolean = false,
            block: RulesBuilder<H, List<String>, D, Unit>.() -> Unit = {}
        ): (List<String>) -> D = TODO()

        @JvmName("contextCsvMapper")
        fun <H, D, C> csvMapper(
            tryAutoCast: Boolean = true,
            allowNotNullAssertion: Boolean = false,
            block: RulesBuilder<H, List<String>, D, C>.() -> Unit = {}
        ): (List<String>, C) -> D = TODO()

        object Header {
            val id = 0
            val userName = 1
            val age = 2
            val tags = 3
            const val SIZE = 4
            val title = "none"
        }
    """

    @Test
    fun mapsSourceOfPlugin() {
        run(
            """
            $dsl
            enum class Role { USER, ADMIN }
            data class User(val id: Int, val name: String, val age: Long, val tags: Set<String>, val role: Role = Role.USER) {
                var size: Int = 0
            }

            val toUser = csvMapper<Header, User> {
                User::name from Header::userName
                User::tags delimiter "|"
                User::size from { it.size }
            }
            val toAdmin = csvMapper<Header, User, Role> {
                User::name from { "${'$'}{it[1]}!" }
                User::role from { this }
                User::tags from { setOf() }
            }

            fun run() = listOf("1", "one", "30", "a|b").let { "${'$'}{toUser(it)} ${'$'}{toUser(it).size} ${'$'}{toAdmin(it, Role.ADMIN)}" }
            """
        ).shouldBe(
            "User(id=1, name=one, age=30, tags=[a, b], role=USER) 4 User(id=1, name=one!, age=30, tags=[], role=ADMIN)"
        )
    }

    @Test
    fun reportsProblemsOfSourceOfPlugin() {
        val result = compile(
            """
            $dsl
            class Columns { val id = 0 }
            data class User(val id: Int, val name: String, val title: String)

            val toUser = csvMapper<Header, User>(tryAutoCast = false) {
                User::title from Header::title
            }
            val toOther = csvMapper<Columns, User>()
            """
        )

        result.exitCode.shouldBe(KotlinCompilation.ExitCode.COMPILATION_ERROR)
        result.messages.shouldContain("KOMM: 'id' (kotlin.String) does not fit 'id' (kotlin.Int) and tryAutoCast is off.")
        result.messages.shouldContain("KOMM: There is no source for 'name': Header has no property 'name'.")
        result.messages.shouldContain("KOMM: Header has no property 'title' for 'title'.")
        result.messages.shouldContain("KOMM: The header of a csv mapper has to be an object.")
    }
}
