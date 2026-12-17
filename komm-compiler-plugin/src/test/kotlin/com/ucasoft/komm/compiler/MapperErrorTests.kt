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
    fun otherStatementsInBlockFail() {
        fails(
            """
            data class Source(val id: Int)
            data class Destination(val id: Int)

            val toDestination = mapper<Source, Destination> {
                println("mapping")
            }
            """,
            "Only mapping rules (from, ifNull, embedded, ignore) are allowed inside mapper { }.",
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
