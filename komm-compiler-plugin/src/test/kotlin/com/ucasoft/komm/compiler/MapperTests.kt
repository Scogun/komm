package com.ucasoft.komm.compiler

import com.tschuchort.compiletesting.SourceFile
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

internal class MapperTests : MapperCompilationTests() {

    @Test
    fun mapsSameNamedProperties() {
        run(
            """
            data class Source(val id: Int, val name: String, val extra: Boolean)
            data class Destination(val name: String, val id: Int)

            val toDestination = mapper<Source, Destination>()

            fun run() = toDestination(Source(1, "one", true))
            """
        ).toString().shouldBe("Destination(name=one, id=1)")
    }

    @Test
    fun infersClassesFromRules() {
        run(
            """
            data class Source(val id: Int, val userName: String)
            data class Destination(val name: String, val id: Int)

            val toDestination = mapper {
                Destination::name from Source::userName
            }

            fun run() = toDestination(Source(1, "one"))
            """
        ).toString().shouldBe("Destination(name=one, id=1)")
    }

    @Test
    fun mapsReadmeExample() {
        run(
            """
            data class Category(val name: String)

            data class SourceObject(
                val id: Int?,
                val userName: String,
                val count: Int,
                val categoryId: Long,
                val details: Details
            )

            data class Details(val description: String)

            data class DestinationObject(
                val id: Int,
                val name: String,
                val count: String,
                val category: Category?,
                val description: String,
                val comment: String = ""
            )

            class Lookup(val categories: Map<Long, Category>)

            val toDestinationObject = mapper<SourceObject, DestinationObject, Lookup> {
                DestinationObject::id ifNull { -1 }
                DestinationObject::name from SourceObject::userName
                DestinationObject::category from { categories[it.categoryId] }
                embedded(SourceObject::details)
            }

            fun run() = toDestinationObject(
                SourceObject(null, "user", 3, 7, Details("text")),
                Lookup(mapOf(7L to Category("food")))
            )
            """
        ).toString().shouldBe(
            "DestinationObject(id=-1, name=user, count=3, category=Category(name=food), description=text, comment=)"
        )
    }

    @Test
    fun computesPropertyFromSource() {
        run(
            """
            data class Source(val name: String, val surname: String)
            data class Destination(val fullName: String, val name: String)

            val toDestination = mapper<Source, Destination> {
                Destination::fullName from { "${'$'}{it.name} ${'$'}{it.surname}" }
            }

            fun run() = toDestination(Source("John", "Doe"))
            """
        ).toString().shouldBe("Destination(fullName=John Doe, name=John)")
    }

    @Test
    fun computedPropertyWinsOverSameNamedSource() {
        run(
            """
            data class Source(val id: Int)
            data class Destination(val id: Int)

            val toDestination = mapper<Source, Destination> {
                Destination::id from { it.id * 10 }
            }

            fun run() = toDestination(Source(4))
            """
        ).toString().shouldBe("Destination(id=40)")
    }

    @Test
    fun givesContextToRules() {
        run(
            """
            data class Source(val categoryId: Int, val name: String)
            data class Destination(val category: String?, val name: String, val owner: String)
            class Lookup(val categories: Map<Int, String>, val owner: String)

            val toDestination = mapper<Source, Destination, Lookup> {
                Destination::category from { categories[it.categoryId] }
                Destination::owner from { owner }
            }

            fun run() = listOf(1, 2).map { toDestination(Source(it, "n"), Lookup(mapOf(1 to "food"), "me")) }
            """
        ).toString().shouldBe("[Destination(category=food, name=n, owner=me), Destination(category=null, name=n, owner=me)]")
    }

    @Test
    fun takesPropertyFromSourceWithAnotherName() {
        run(
            """
            data class Source(val userId: Int)
            data class Destination(val id: Int)

            val toDestination = mapper<Source, Destination> {
                Destination::id from Source::userId
            }

            fun run() = toDestination(Source(7))
            """
        ).toString().shouldBe("Destination(id=7)")
    }

    @Test
    fun takesPropertyFromSourceObject() {
        run(
            """
            object Settings {
                val title = "komm"
                val size = 3
            }
            data class Destination(val name: String, val count: Int)

            val toDestination = mapper<Settings, Destination> {
                Destination::name from Settings::title
                Destination::count from Settings::size
            }

            fun run() = toDestination(Settings)
            """
        ).toString().shouldBe("Destination(name=komm, count=3)")
    }

    @Test
    fun ignoredPropertyKeepsDefault() {
        run(
            """
            data class Source(val id: Int, val comment: String)
            data class Destination(val id: Int, val comment: String = "none") {
                var note: String = "initial"
            }
            class Note(val note: String, val id: Int)

            val toDestination = mapper<Source, Destination> {
                ignore(Destination::comment)
            }
            val fromNote = mapper<Note, Destination> {
                ignore(Destination::note)
            }

            fun run() = toDestination(Source(1, "text")).comment + "/" + fromNote(Note("text", 1)).note
            """
        ).shouldBe("none/initial")
    }

    @Test
    fun missingSourceKeepsConstructorDefault() {
        run(
            """
            data class Source(val id: Int)
            data class Destination(val id: Int, val comment: String = "none", val locationId: Long? = 5)

            val toDestination = mapper<Source, Destination>()

            fun run() = toDestination(Source(1))
            """
        ).toString().shouldBe("Destination(id=1, comment=none, locationId=5)")
    }

    @Test
    fun substitutesNullSource() {
        run(
            """
            data class Source(val id: Long?, val userId: Long?, val name: String?)
            data class Destination(val id: Long, val key: Long, val name: String?)
            class Ids(var next: Long) { fun nextId() = next++ }

            val toDestination = mapper<Source, Destination, Ids> {
                Destination::id ifNull { nextId() }
                Destination::key from Source::userId ifNull { nextId() }
            }

            fun run(): String {
                val ids = Ids(100)
                return listOf(Source(1, 2, "a"), Source(null, null, null), Source(null, 3, null))
                    .joinToString { toDestination(it, ids).toString() }
            }
            """
        ).shouldBe(
            "Destination(id=1, key=2, name=a), Destination(id=100, key=101, name=null), Destination(id=102, key=3, name=null)"
        )
    }

    @Test
    fun assignsMutablePropertiesAfterConstruction() {
        run(
            """
            data class Source(val id: Int, val name: String, val age: Int?, val hidden: String)
            class Destination(val id: Int) {
                var name: String = ""
                var age: Int = -1
                var title: String = "untouched"
                var hidden: String = "private"
                    private set
                val computed get() = "${'$'}id ${'$'}name ${'$'}age ${'$'}title ${'$'}hidden"
            }

            val toDestination = mapper<Source, Destination> {
                Destination::age ifNull { 18 }
            }

            fun run() = toDestination(Source(1, "one", null, "public")).computed
            """
        ).shouldBe("1 one 18 untouched private")
    }

    @Test
    fun usesEmbeddedSources() {
        run(
            """
            data class Account(val id: Int, val name: String)
            data class Bank(val bankName: String, val name: String)
            data class Source(val account: Account, val bank: Bank, val id: Int)
            data class Destination(val id: Int, val name: String, val bankName: String)

            val toDestination = mapper<Source, Destination> {
                embedded(Source::account, Source::bank)
                Destination::name from { it.account.name }
            }

            fun run() = toDestination(Source(Account(1, "account"), Bank("bank", "other"), 2))
            """
        ).toString().shouldBe("Destination(id=2, name=account, bankName=bank)")
    }

    @Test
    fun nullableEmbeddedSourceMakesPropertiesNullable() {
        run(
            """
            data class Account(val id: Int, val name: String, val order: Int)
            data class Source(val account: Account?)
            data class Destination(val id: Int, val name: String?, val order: String)

            val toDestination = mapper<Source, Destination> {
                embedded(Source::account)
                Destination::id ifNull { 25 }
                Destination::order ifNull { "none" }
            }

            fun run() = toDestination(Source(null)).toString() + toDestination(Source(Account(10, "a", 3)))
            """
        ).shouldBe("Destination(id=25, name=null, order=none)Destination(id=10, name=a, order=3)")
    }

    @Test
    fun castsToAnotherType() {
        run(
            """
            data class Source(val id: Int, val count: String, val total: Int, val rate: Int?, val size: Int?, val code: Char)
            data class Destination(val id: String, val count: Int, val total: Long, val rate: String?, val size: Long, val code: Int)

            val toDestination = mapper<Source, Destination>(allowNotNullAssertion = true)

            fun run() = toDestination(Source(1, "2", 3, null, 5, 'A'))
            """
        ).toString().shouldBe("Destination(id=1, count=2, total=3, rate=null, size=5, code=65)")
    }

    @Test
    fun assertsNotNullWhenAllowed() {
        run(
            """
            data class Source(val id: Int?)
            data class Destination(val id: Int)

            val toDestination = mapper<Source, Destination>(allowNotNullAssertion = true)

            fun run() = toDestination(Source(3)).toString() + runCatching { toDestination(Source(null)) }.exceptionOrNull()?.javaClass?.simpleName
            """
        ).shouldBe("Destination(id=3)NullPointerException")
    }

    @Test
    fun rulesCanUseValuesAroundTheMapper() {
        run(
            """
            data class Source(val id: Int)
            data class Destination(val id: Int, val label: String, val twice: Int)

            val twice: Unit.(Source) -> Int = { it.id * 2 }

            fun createMapper(prefix: String) = mapper<Source, Destination> {
                Destination::label from { prefix + it.id }
                Destination::twice from twice
            }

            fun run() = createMapper("#")(Source(4))
            """
        ).toString().shouldBe("Destination(id=4, label=#4, twice=8)")
    }

    @Test
    fun mapsGenericClasses() {
        run(
            """
            data class Source<T>(val value: T, val id: Int)
            data class Destination<T>(val value: T, val id: Long)

            val toDestination = mapper<Source<String>, Destination<String>>()

            fun run() = toDestination(Source("text", 1))
            """
        ).toString().shouldBe("Destination(value=text, id=1)")
    }

    @Test
    fun mapsJavaSourceByGetters() {
        run(
            """
            data class Destination(val name: String, val url: String, val urlText: String?, val count: Long)

            val toDestination = mapper<JavaSource, Destination>()

            fun run() = toDestination(JavaSource())
            """,
            SourceFile.java(
                "JavaSource.java",
                """
                package test;

                public class JavaSource {
                    public String getName() { return "java"; }
                    public String getURL() { return "url"; }
                    public String getURLText() { return null; }
                    public int getCount() { return 3; }
                    public String name() { return "wrong"; }
                }
                """
            )
        ).toString().shouldBe("Destination(name=java, url=url, urlText=null, count=3)")
    }

    @Test
    fun mapperCanBeDeclaredAnywhere() {
        run(
            """
            data class Source(val id: Int)
            data class Destination(val id: Int, val tag: String = "")

            class Mappers(private val tag: String) {
                val member = mapper<Source, Destination> { Destination::tag from { tag } }

                fun local(source: Source): Destination {
                    val local = mapper<Source, Destination> { Destination::tag from { tag + "!" } }
                    return local(source)
                }
            }

            fun run() = Mappers("m").member(Source(1)).tag + Mappers("l").local(Source(2)).tag + listOf(Source(3)).map(mapper<Source, Destination>())
            """
        ).shouldBe("ml![Destination(id=3, tag=)]")
    }

    @Test
    fun printsPlanWhenDumpIsOn() {
        val result = compile(
            """
            data class Account(val name: String)
            data class Source(val id: Int?, val account: Account?, val count: Int)
            data class Destination(val id: Int, val name: String?, val count: String, val comment: String = "", val date: Long)

            val toDestination = mapper<Source, Destination> {
                embedded(Source::account)
                Destination::id ifNull { 0 }
                Destination::date from { 1L }
            }
            """,
            dump = true
        )

        result.messages.replace("\r\n", "\n").shouldContainMessage(
            """
            KOMM: mapper Source -> Destination
              id <- id ?: <substitute>
              name <- account?.name
              count <- count.toString()
              comment <- <default>
              date <- <explicit>
            """.trimIndent()
        )
    }

    private fun String.shouldContainMessage(message: String) = (message in this).shouldBe(true)
}
