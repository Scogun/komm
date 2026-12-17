package com.ucasoft.komm.compiler

import com.tschuchort.compiletesting.SourceFile
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/** Conversions which the plugin does by itself: enums, collections and strings of collections. */
internal class ConversionTests : MapperCompilationTests() {

    @Test
    fun mapsReadmeExample() {
        run(
            """
            enum class SourceEnum { UP, DOWN, LEFT, RIGHT }

            enum class DestinationEnum { UP, DOWN, OTHER }

            data class SourceObject(
                val direction: SourceEnum,
                val previous: SourceEnum?,
                val ids: List<Int>,
                val tags: List<String>,
                val codes: String
            )

            data class DestinationObject(
                val direction: DestinationEnum,
                val previous: DestinationEnum,
                val ids: Set<String>,
                val tags: String,
                val codes: MutableList<Int>
            )

            val toDestinationObject = mapper<SourceObject, DestinationObject> {
                DestinationObject::direction ifUnknown { DestinationEnum.OTHER }
                DestinationObject::previous ifNull { DestinationEnum.UP } ifUnknown { DestinationEnum.OTHER }
                DestinationObject::codes delimiter ";"
            }

            fun run() = toDestinationObject(SourceObject(SourceEnum.LEFT, null, listOf(1, 2, 2), listOf("a", "b"), "3;4"))
            """
        ).toString().shouldBe("DestinationObject(direction=OTHER, previous=UP, ids=[1, 2], tags=a, b, codes=[3, 4])")
    }

    @Test
    fun mapsEnumByNamesOfConstants() {
        run(
            """
            enum class Side { UP, DOWN }
            enum class Direction { DOWN, OTHER, UP }
            data class Source(val side: Side, val direction: Side)
            data class Destination(val direction: Direction, val side: Side)

            val toDestination = mapper<Source, Destination>()

            fun run() = Side.entries.map { toDestination(Source(it, it)) }
            """
        ).toString().shouldBe("[Destination(direction=UP, side=UP), Destination(direction=DOWN, side=DOWN)]")
    }

    @Test
    fun computesEnumOfUnknownConstant() {
        run(
            """
            enum class Side { UP, DOWN, LEFT, RIGHT }
            enum class Direction { UP, DOWN, OTHER }
            data class Source(val direction: Side, val heading: Side, val turn: Side)
            data class Destination(val direction: Direction, val course: Direction, val turn: Direction?)
            class Fallback(val direction: Direction)

            val toDestination = mapper<Source, Destination, Fallback> {
                Destination::direction ifUnknown { direction }
                Destination::course from Source::heading ifUnknown { if (it.heading == Side.LEFT) Direction.DOWN else direction }
                Destination::turn ifUnknown { null }
            }

            fun run() = listOf(Side.UP, Side.LEFT, Side.RIGHT).map { toDestination(Source(it, it, it), Fallback(Direction.OTHER)) }
            """
        ).toString().shouldBe(
            "[Destination(direction=UP, course=UP, turn=UP), Destination(direction=OTHER, course=DOWN, turn=null), " +
                    "Destination(direction=OTHER, course=OTHER, turn=null)]"
        )
    }

    @Test
    fun mapsNullableEnum() {
        run(
            """
            enum class Side { UP, DOWN, LEFT }
            enum class Direction { UP, DOWN, NONE, OTHER }
            data class Source(val direction: Side?, val heading: Side?, val turn: Side?, val course: Side?)
            data class Destination(val direction: Direction?, val course: Direction, val turn: Direction, val heading: Direction) {
                var last: Direction? = Direction.NONE
            }

            val toDestination = mapper<Source, Destination>(allowNotNullAssertion = true) {
                Destination::direction ifUnknown { Direction.OTHER }
                Destination::course from Source::heading ifNull { Direction.NONE } ifUnknown { Direction.OTHER }
                Destination::turn ifUnknown { Direction.OTHER } ifNull { Direction.NONE }
                Destination::heading ifUnknown { Direction.OTHER }
                Destination::last from Source::direction ifUnknown { null }
            }

            fun run() = listOf(Side.UP, Side.LEFT, null).joinToString("\n") {
                runCatching { toDestination(Source(it, it, it, Side.DOWN)).let { result -> "${'$'}result ${'$'}{result.last}" } }
                    .getOrElse { exception -> exception.javaClass.simpleName }
            }
            """
        ).shouldBe(
            """
            Destination(direction=UP, course=UP, turn=UP, heading=UP) UP
            Destination(direction=OTHER, course=OTHER, turn=OTHER, heading=OTHER) null
            NullPointerException
            """.trimIndent()
        )
    }

    @Test
    fun mapsEnumOfLibraries() {
        run(
            """
            import java.util.concurrent.TimeUnit

            enum class Level { WARNING, ERROR, HIDDEN }
            enum class Unit { SECONDS, MINUTES, OTHER }
            data class Source(val level: DeprecationLevel, val unit: TimeUnit, val back: Level, val time: Unit)
            data class Destination(val level: Level, val unit: Unit, val back: DeprecationLevel, val time: TimeUnit?)

            val toDestination = mapper<Source, Destination> {
                Destination::unit ifUnknown { Unit.OTHER }
                Destination::time ifUnknown { null }
            }

            fun run() = toDestination(Source(DeprecationLevel.ERROR, TimeUnit.DAYS, Level.HIDDEN, Unit.MINUTES)).toString() +
                toDestination(Source(DeprecationLevel.WARNING, TimeUnit.SECONDS, Level.ERROR, Unit.OTHER))
            """
        ).shouldBe(
            "Destination(level=ERROR, unit=OTHER, back=HIDDEN, time=MINUTES)" +
                    "Destination(level=WARNING, unit=SECONDS, back=ERROR, time=null)"
        )
    }

    @Test
    fun convertsElementsOfCollection() {
        run(
            """
            import java.util.SortedSet

            enum class Side { UP, DOWN }
            enum class Direction { UP, DOWN, OTHER }
            data class Source(
                val ids: List<Int>,
                val names: List<String>,
                val counts: Set<Int>,
                val sides: List<Side>,
                val groups: List<Set<Int>>,
                val sorted: List<String>,
                val same: MutableList<Int>,
                val copy: List<Int>,
                val hashed: List<Int>
            )
            data class Destination(
                val ids: List<String>,
                val names: Set<Int>,
                val counts: Collection<Long>,
                val sides: MutableSet<Direction>,
                val groups: Iterable<List<String>>,
                val sorted: SortedSet<Int>,
                val same: List<Int>,
                val copy: MutableList<Int>,
                val hashed: HashSet<String>
            )

            val toDestination = mapper<Source, Destination>()

            fun run(): String {
                val source = Source(
                    listOf(1, 2), listOf("3", "4", "3"), setOf(5), listOf(Side.DOWN, Side.UP),
                    listOf(setOf(6, 7), setOf()), listOf("9", "8"), mutableListOf(10), listOf(11), listOf(13, 13)
                )
                val result = toDestination(source)
                result.copy.add(12)
                return "${'$'}result ${'$'}{result.ids[0].length} ${'$'}{source.copy} ${'$'}{result.same === source.same}"
            }
            """
        ).shouldBe(
            "Destination(ids=[1, 2], names=[3, 4], counts=[5], sides=[DOWN, UP], groups=[[6, 7], []], sorted=[8, 9], " +
                    "same=[10], copy=[11, 12], hashed=[13]) 1 [11] true"
        )
    }

    @Test
    fun convertsNullableCollection() {
        run(
            """
            data class Tags(val tags: List<Int>?)
            data class Source(val ids: List<Int>?, val names: List<Int>?, val counts: Set<Int>?, val codes: List<Int?>, val keys: List<Int?>, val box: Tags?)
            data class Destination(val ids: List<String>?, val names: List<String>, val codes: List<String?>, val keys: Set<Long>, val tags: List<String>?) {
                var counts: List<String> = listOf("none")
            }

            val toDestination = mapper<Source, Destination>(allowNotNullAssertion = true) {
                Destination::names ifNull { listOf("empty") }
                embedded(Source::box)
            }

            fun run() = toDestination(Source(listOf(1), listOf(2), setOf(3), listOf(4, null), listOf(5), Tags(listOf(6)))).let { "${'$'}it ${'$'}{it.counts}" } + "\n" +
                runCatching { toDestination(Source(null, null, null, listOf(), listOf(), null)) }.exceptionOrNull()?.javaClass?.simpleName + "\n" +
                toDestination(Source(null, null, setOf(), listOf(), listOf(), Tags(null))).let { "${'$'}it ${'$'}{it.counts}" } + "\n" +
                runCatching { toDestination(Source(null, null, setOf(), listOf(), listOf(7, null), null)) }.exceptionOrNull()?.javaClass?.simpleName
            """
        ).shouldBe(
            """
            Destination(ids=[1], names=[2], codes=[4, null], keys=[5], tags=[6]) [3]
            NullPointerException
            Destination(ids=null, names=[empty], codes=[], keys=[], tags=null) []
            NullPointerException
            """.trimIndent()
        )
    }

    @Test
    fun joinsCollectionIntoStringAndSplitsItBack() {
        run(
            """
            data class Source(val ids: List<Int>, val names: Set<String>?, val codes: String, val keys: String?, val tags: String, val labels: String?) {
                val words = "h i"
            }
            data class Destination(val ids: String, val names: String?, val codes: List<Int>, val keys: Set<String>?, val tags: MutableList<String>, val marks: List<Long>) {
                var words: List<String> = listOf()
            }

            val separator = "-"

            val toDestination = mapper<Source, Destination> {
                Destination::names delimiter "/"
                Destination::tags delimiter separator + ">"
                Destination::marks from Source::labels delimiter ";" ifNull { listOf(0) }
                Destination::words delimiter " "
            }

            fun run() = toDestination(Source(listOf(1, 2), setOf("a", "b"), "3, 4", "c, d, c", "e->f", "5;6")).let { "${'$'}it ${'$'}{it.words}" } +
                toDestination(Source(listOf(), null, "7", null, "g", null))
            """
        ).shouldBe(
            "Destination(ids=1, 2, names=a/b, codes=[3, 4], keys=[c, d], tags=[e, f], marks=[5, 6]) [h, i]" +
                    "Destination(ids=, names=null, codes=[7], keys=null, tags=[g], marks=[0])"
        )
    }

    @Test
    fun convertsCollectionOfJava() {
        run(
            """
            data class Destination(val names: List<String>, val ids: Set<Long>, val tags: String)

            val toDestination = mapper<JavaSource, Destination>()

            fun run() = toDestination(JavaSource())
            """,
            SourceFile.java(
                "JavaSource.java",
                """
                package test;

                import java.util.Arrays;
                import java.util.List;

                public class JavaSource {
                    public List<String> getNames() { return Arrays.asList("a", "b"); }
                    public List<Integer> getIds() { return Arrays.asList(1, 2, 1); }
                    public List<String> getTags() { return Arrays.asList("c", "d"); }
                }
                """
            )
        ).toString().shouldBe("Destination(names=[a, b], ids=[1, 2], tags=c, d)")
    }

    @Test
    fun printsConversionsWhenDumpIsOn() {
        val result = compile(
            """
            enum class Side { UP }
            enum class Direction { UP }
            data class Source(val side: Side, val turn: Side?, val ids: List<Int?>?, val names: List<Side>, val tags: Set<Int>, val codes: String)
            data class Destination(val side: Direction, val turn: Direction?, val ids: Set<String?>?, val names: List<Direction>, val tags: String, val codes: Set<Int>)

            val toDestination = mapper<Source, Destination>()
            """,
            dump = true
        )

        (
            """
            KOMM: mapper Source -> Destination
              side <- Direction.valueOf(side.name)
              turn <- turn?.let { Direction.valueOf(it.name) }
              ids <- ids?.map { it?.toString() }?.toSet()
              names <- names.map { Direction.valueOf(it.name) }
              tags <- tags.joinToString()
              codes <- codes.split().map { it.toInt() }.toSet()
            """.trimIndent() in result.messages.replace("\r\n", "\n")
        ).shouldBe(true)
    }
}
