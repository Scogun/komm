package com.ucasoft.komm.compiler

import com.tschuchort.compiletesting.KotlinCompilation
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test

internal class MapperErrorTests : MapperCompilationTests() {

    @Test
    fun noSourceFails() {
        fails(
            """
            data class Source(val id: Int)
            data class Destination(val id: Int, val name: String)

            val toDestination = mapper<Source, Destination>()
            """,
            "There is no source for 'name': Source has no property 'name'. Add a rule: Destination::name from { ... }.",
            "val toDestination"
        )
    }

    @Test
    fun nullableSourceForNotNullPropertyFails() {
        fails(
            """
            data class Source(val id: Int?)
            data class Destination(val id: Int)

            val toDestination = mapper<Source, Destination>()
            """,
            "'id' can be null, but 'id' can not. Add ifNull { ... } to the rule of 'id' or set allowNotNullAssertion = true."
        )
    }

    @Test
    fun nullableEmbeddedSourceForNotNullPropertyFails() {
        fails(
            """
            data class Account(val name: String)
            data class Source(val account: Account?)
            data class Destination(val name: String)

            val toDestination = mapper<Source, Destination> {
                embedded(Source::account)
            }
            """,
            "'account.name' can be null, but 'name' can not."
        )
    }

    @Test
    fun autoCastOffFails() {
        fails(
            """
            data class Source(val id: Int)
            data class Destination(val id: String)

            val toDestination = mapper<Source, Destination>(tryAutoCast = false)
            """,
            "'id' (kotlin.Int) does not fit 'id' (kotlin.String) and tryAutoCast is off."
        )
    }

    @Test
    fun unknownConversionFails() {
        fails(
            """
            class Money(val amount: Int)
            data class Source(val price: Int)
            data class Destination(val price: Money)

            val toDestination = mapper<Source, Destination>()
            """,
            "'price' (kotlin.Int) does not fit 'price' (test.Money) and there is no toMoney() to convert it. Add a rule: Destination::price from { ... }."
        )
    }

    @Test
    fun ambiguousEmbeddedSourceFails() {
        fails(
            """
            data class Account(val name: String)
            data class Profile(val name: String)
            data class Source(val account: Account, val profile: Profile)
            data class Destination(val name: String)

            val toDestination = mapper<Source, Destination> {
                embedded(Source::account, Source::profile)
            }
            """,
            "'name' is found in more than one embedded source (account.name, profile.name). Add an explicit rule: Destination::name from { ... }."
        )
    }

    @Test
    fun ruleForMissingSourceFails() {
        fails(
            """
            data class Source(val id: Int)
            data class Destination(val id: Int, val name: String = "")
            val Source.title get() = "extension"

            val toDestination = mapper<Source, Destination> {
                Destination::id from Source::id
                Destination::name from Source::title
            }
            """,
            "Source has no property 'title' for 'name'.",
            "Destination::name from Source::title"
        )
    }

    @Test
    fun nullSubstituteWithoutSourceFails() {
        fails(
            """
            data class Source(val id: Int)
            data class Destination(val id: Int, val name: String = "")

            val toDestination = mapper<Source, Destination> {
                Destination::name ifNull { "none" }
            }
            """,
            "Source has no property 'name' for 'name'.",
            "Destination::name ifNull"
        )
    }

    @Test
    fun ignoreWithoutDefaultFails() {
        fails(
            """
            data class Source(val id: Int)
            data class Destination(val id: Int)

            val toDestination = mapper<Source, Destination> {
                ignore(Destination::id)
            }
            """,
            "'id' can not be ignored: it is a constructor parameter without a default value.",
            "ignore(Destination::id)"
        )
    }

    @Test
    fun ruleForNotMappedPropertyFails() {
        fails(
            """
            data class Source(val id: Int)
            data class Destination(val id: Int) {
                val label: String get() = "label"
            }

            val toDestination = mapper<Source, Destination> {
                Destination::label from { "other" }
            }
            """,
            "'label' is not a constructor parameter or a mutable property of Destination.",
            "Destination::label from"
        )
    }

    @Test
    fun secondRuleForPropertyFails() {
        fails(
            """
            data class Source(val id: Int)
            data class Destination(val id: Int)

            val toDestination = mapper<Source, Destination> {
                Destination::id from { 1 }
                Destination::id ifNull { 2 }
            }
            """,
            "There is more than one rule for 'id'.",
            "Destination::id ifNull"
        )
    }

    @Test
    fun ruleValueOfWrongTypeFails() {
        val result = compile(
            """
            data class Source(val id: Int?)
            data class Destination(val id: Int, val name: String, val note: String?)

            val toDestination = mapper<Source, Destination> {
                Destination::id ifNull { "none" }
                Destination::name from { 5 }
                Destination::note from { null }
            }
            """
        )

        result.exitCode.shouldBe(KotlinCompilation.ExitCode.COMPILATION_ERROR)
        result.messages.shouldContain("Test.kt:10:17 KOMM: The value of the rule does not fit 'id' (kotlin.Int).")
        result.messages.shouldContain("Test.kt:11:17 KOMM: The value of the rule does not fit 'name' (kotlin.String).")
        result.messages.shouldNotContain("'note'")
    }

    @Test
    fun unknownEnumConstantFails() {
        val result = compile(
            """
            enum class Side { UP, DOWN, LEFT, RIGHT }
            enum class Direction { UP, DOWN, LEFT, OTHER }
            enum class Turn { UP, DOWN, RIGHT }
            data class Source(val direction: Side, val turn: Side, val sides: List<Side>)
            data class Destination(val direction: Direction, val turn: Turn?, val sides: List<Direction>)

            val toDestination = mapper<Source, Destination> {
                Destination::turn ifNull { Turn.UP }
            }
            """
        )

        result.exitCode.shouldBe(KotlinCompilation.ExitCode.COMPILATION_ERROR)
        result.messages.shouldContain(
            "KOMM: RIGHT of test.Side has no constant with the same name in test.Direction. " +
                    "Add ifUnknown { ... } to the rule of 'direction'."
        )
        result.messages.shouldContain(
            "Test.kt:13:17 KOMM: LEFT of test.Side has no constant with the same name in test.Turn. " +
                    "Add ifUnknown { ... } to the rule of 'turn'."
        )
        result.messages.shouldContain(
            "KOMM: 'sides' (kotlin.collections.List<test.Side>) does not fit 'sides' (kotlin.collections.List<test.Direction>): " +
                    "RIGHT of test.Side has no constant with the same name in test.Direction. " +
                    "Add a rule: Destination::sides from { ... }."
        )
    }

    @Test
    fun severalUnknownEnumConstantsFail() {
        fails(
            """
            enum class Side { UP, DOWN, LEFT, RIGHT }
            enum class Direction { UP, DOWN, OTHER }
            data class Source(val direction: Side)
            data class Destination(val direction: Direction)

            val toDestination = mapper<Source, Destination>()
            """,
            "LEFT, RIGHT of test.Side have no constants with the same names in test.Direction. " +
                    "Add ifUnknown { ... } to the rule of 'direction'."
        )
    }

    @Test
    fun conversionRuleForOtherTypeFails() {
        val result = compile(
            """
            enum class Side { UP }
            data class Source(val id: Int, val side: Side, val name: String, val ids: List<Int>, val count: Int?)
            data class Destination(val id: String, val side: Side, val name: String, val ids: Set<Int>, val count: Int, val note: String = "")

            val toDestination = mapper<Source, Destination> {
                Destination::id ifUnknown { "none" }
                Destination::side ifUnknown { Side.UP }
                Destination::name delimiter ";"
                Destination::ids delimiter ";"
                Destination::count ifNull { 0 } ifNull { 1 }
                Destination::note delimiter ";"
            }
            """
        )

        result.exitCode.shouldBe(KotlinCompilation.ExitCode.COMPILATION_ERROR)
        listOf("id", "side").forEach {
            result.messages.shouldContain("KOMM: ifUnknown can not be used for '$it': it is not an enum which is mapped from another enum.")
        }
        listOf("name", "ids").forEach {
            result.messages.shouldContain(
                "KOMM: delimiter can not be used for '$it': " +
                        "it is not a string which is mapped from a collection, or a collection which is mapped from a string."
            )
        }
        result.messages.shouldContain("Test.kt:15:17 KOMM: There is more than one ifNull for 'count'.")
        result.messages.shouldContain("Test.kt:16:17 KOMM: Source has no property 'note' for 'note'.")
        result.messages.shouldNotContain("'count' can be null")
        result.messages.shouldNotContain("can not be used for 'note'")
    }

    @Test
    fun unknownEnumValueOfWrongTypeFails() {
        fails(
            """
            enum class Side { UP, DOWN }
            enum class Direction { UP }
            data class Source(val direction: Side)
            data class Destination(val direction: Direction)

            val toDestination = mapper<Source, Destination> {
                Destination::direction ifUnknown { "none" }
            }
            """,
            "The value of ifUnknown does not fit 'direction' (test.Direction).",
            "Destination::direction ifUnknown"
        )
    }

    @Test
    fun collectionWhichCanNotBeConvertedFails() {
        val result = compile(
            """
            class Money(val amount: Int)
            data class Source(val prices: List<Int>, val ids: List<Int?>, val names: List<Int>, val codes: List<Int>?, val tags: String)
            data class Destination(val prices: Set<Money>, val ids: List<Int>, val names: ArrayList<String>, val codes: List<String>, val tags: List<Money>)

            val toDestination = mapper<Source, Destination>()
            val toStrictDestination = mapper<Source, Destination>(tryAutoCast = false, allowNotNullAssertion = true)
            """
        )

        result.exitCode.shouldBe(KotlinCompilation.ExitCode.COMPILATION_ERROR)
        result.messages.shouldContain(
            "KOMM: 'prices' (kotlin.collections.List<kotlin.Int>) does not fit 'prices' (kotlin.collections.Set<test.Money>): " +
                    "there is no toMoney() to convert kotlin.Int to test.Money. Add a rule: Destination::prices from { ... }."
        )
        result.messages.shouldContain(
            "KOMM: 'ids' (kotlin.collections.List<kotlin.Int?>) does not fit 'ids' (kotlin.collections.List<kotlin.Int>): " +
                    "kotlin.Int? can be null, but kotlin.Int can not. Add a rule: Destination::ids from { ... }."
        )
        result.messages.shouldContain(
            "KOMM: 'names' (kotlin.collections.List<kotlin.Int>) does not fit 'names' (java.util.ArrayList<kotlin.String>): " +
                    "kotlin.collections has no toArrayList() to make java.util.ArrayList<kotlin.String>. Add a rule: Destination::names from { ... }."
        )
        result.messages.shouldContain("KOMM: 'codes' can be null, but 'codes' can not.")
        result.messages.shouldContain(
            "KOMM: 'tags' (kotlin.String) does not fit 'tags' (kotlin.collections.List<test.Money>): " +
                    "there is no toMoney() to convert kotlin.String to test.Money. Add a rule: Destination::tags from { ... }."
        )
        result.messages.shouldContain(
            "KOMM: 'prices' (kotlin.collections.List<kotlin.Int>) does not fit 'prices' (kotlin.collections.Set<test.Money>) and tryAutoCast is off."
        )
    }

    @Test
    fun referenceToPropertyOfInstanceFails() {
        fails(
            """
            data class Source(val userId: Int)
            data class Destination(val id: Int)

            val first = Source(1)
            val toDestination = mapper<Source, Destination> {
                Destination::id from first::userId
            }
            """,
            "A reference to a property of an instance can not be a source: use Type::property.",
            "Destination::id from first::userId"
        )
    }

    @Test
    fun otherStatementsInBlockFail() {
        fails(
            """
            data class Source(val id: Int)
            data class Destination(val id: Int)

            val toDestination = mapper<Source, Destination> {
                println("mapping")
            }
            """,
            "Only mapping rules (from, ifNull, ifUnknown, delimiter, embedded, use, ignore) are allowed inside mapper { }.",
            "println"
        )
    }

    @Test
    fun rulesOutsideOfLambdaFail() {
        fails(
            """
            data class Source(val id: Int)
            data class Destination(val id: Int)

            val rules: com.ucasoft.komm.dsl.MapperBuilder<Source, Destination, Unit>.() -> Unit = {}
            val toDestination = mapper<Source, Destination>(block = rules)
            """,
            "The rules of a mapper have to be written in place: mapper { ... }."
        )
    }

    @Test
    fun notConstantOptionFails() {
        fails(
            """
            data class Source(val id: Int)
            data class Destination(val id: Int)

            fun create(cast: Boolean) = mapper<Source, Destination>(tryAutoCast = cast)
            """,
            "'tryAutoCast' has to be a constant: true or false."
        )
    }

    @Test
    fun destinationWithoutAccessibleConstructorFails() {
        fails(
            """
            data class Source(val id: Int)
            class Destination private constructor(val id: Int)

            val toDestination = mapper<Source, Destination>()
            """,
            "The destination of a mapper has to be a class which can be created with an accessible constructor."
        )
    }

    @Test
    fun abstractDestinationFails() {
        fails(
            """
            data class Source(val id: Int)
            abstract class Destination(val id: Int)

            val toDestination = mapper<Source, Destination>()
            """,
            "The destination of a mapper has to be a class which can be created with an accessible constructor."
        )
    }

    @Test
    fun typeParameterAsSourceFails() {
        fails(
            """
            data class Destination(val id: Int)

            fun <S> create() = mapper<S, Destination>()
            """,
            "The source of a mapper has to be a class."
        )
    }

    @Test
    fun ruleWhichUsesBuilderFails() {
        fails(
            """
            data class Source(val id: Int)
            data class Destination(val id: Int, val name: String = "")

            val toDestination = mapper<Source, Destination> {
                Destination::id from { ignore(Destination::name); 1 }
            }
            """,
            "A value of a rule can not use the mapper builder."
        )
    }

    @Test
    fun redundantNullSubstituteWarns() {
        val result = compile(
            """
            data class Source(val id: Int)
            data class Destination(val id: Int)

            val toDestination = mapper<Source, Destination> {
                Destination::id ifNull { 0 }
            }
            """
        )

        result.exitCode.shouldBe(KotlinCompilation.ExitCode.OK)
        result.messages.shouldContain("KOMM: ifNull is redundant for 'id': 'id' is never null.")
    }

    @Test
    fun reportsEveryProblemOfMapper() {
        val result = compile(
            """
            data class Source(val id: Int?)
            data class Destination(val id: Int, val name: String, val age: Int)

            val toDestination = mapper<Source, Destination>()
            """
        )

        result.exitCode.shouldBe(KotlinCompilation.ExitCode.COMPILATION_ERROR)
        result.messages.shouldContain("'id' can be null")
        result.messages.shouldContain("There is no source for 'name'")
        result.messages.shouldContain("There is no source for 'age'")
    }
}
