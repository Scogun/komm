package com.ucasoft.komm.logic

import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

internal class MappingPlannerTests {

    internal class Case(
        val name: String,
        val source: List<PropertyInfo>,
        val destination: List<PropertyInfo>,
        val expected: String,
        val diagnostics: List<String> = emptyList(),
        val overrides: Map<String, SlotRules> = emptyMap(),
        val embedded: List<String> = emptyList(),
        val config: MappingConfig = MappingConfig(),
        val classes: Map<String, List<PropertyInfo>> = emptyMap()
    ) {
        override fun toString() = name
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("priority", "nullability", "autoCast", "embedded", "defaults", "sourceNames")
    fun plans(case: Case) {
        val result = plan(
            MappingSpec(
                ClassInfo("test.Source", case.source),
                ClassInfo("test.Destination", case.destination),
                case.overrides,
                case.embedded,
                case.config
            ),
            Types(case.classes)
        )

        result.describe().shouldBe(case.expected)
        result.diagnostics.map { it::class.simpleName }.shouldContainExactly(case.diagnostics)
    }

    @Test
    fun reportsEveryProblemWhenReportDoesNotThrow() {
        val result = plan(
            MappingSpec(
                ClassInfo("test.Source", listOf(source("id", INT.nullable()), source("name", INT))),
                ClassInfo("test.Destination", listOf(ctor("id", INT), ctor("name", STRING), ctor("age", INT))),
                config = MappingConfig(tryAutoCast = false)
            ),
            Types()
        )

        result.hasErrors.shouldBe(true)
        result.diagnostics.map { it::class.simpleName }
            .shouldContainExactly("AutoCastDisabled", "AutoCastDisabled", "NoMapping")
    }

    @Test
    fun stopsAtTheFirstProblemWhenReportThrows() {
        val reported = mutableListOf<Diagnostic>()
        val planner = MappingPlanner(
            MappingSpec(
                ClassInfo("test.Source", emptyList()),
                ClassInfo("test.Destination", listOf(ctor("id", INT), ctor("name", STRING)))
            ),
            Types()
        ) {
            reported.add(it)
            throw IllegalStateException()
        }

        runCatching { planner.constructorSlots.forEach(planner::planSlot) }.isFailure.shouldBe(true)
        reported.map { (it as Diagnostic.NoMapping).slot.name }.shouldContainExactly("id")
    }

    @Test
    fun readsRulesOnlyWhenTheyAreNeeded() {
        val read = mutableListOf<String>()
        val rules = object : SlotRules {
            override val explicit: Any?
                get() = "resolver".also { read.add("explicit") }
            override val sourceName: String?
                get() = null.also { read.add("sourceName") }
            override val member: MemberRules?
                get() = null.also { read.add("member") }
        }

        plan(
            MappingSpec(
                ClassInfo("test.Source", listOf(source("id", { error("The source type is not needed") }))),
                ClassInfo("test.Destination", listOf(ctor("id", { error("The slot type is not needed") }))),
                mapOf("id" to rules)
            ),
            Types()
        ).describe().shouldBe("id <- <explicit>")

        read.shouldContainExactly("explicit")
    }

    /** Assignable when the class is the same (or the target is Any) and null is not lost. */
    private class Types(private val classes: Map<String, List<PropertyInfo>> = emptyMap()) : TypeRelations {

        override fun isAssignable(from: TypeInfo, to: TypeInfo) =
            (from.fqName == to.fqName || to.fqName == "kotlin.Any") && (to.nullable || !from.nullable)

        override fun findCast(from: TypeInfo, to: TypeInfo): Any? = when {
            from.fqName == LIST.fqName && to.fqName == SET.fqName -> "plugin"
            from.fqName == SET.fqName && to.fqName == LIST.fqName -> object : DescribedCast {
                override fun describe(value: String, safeCall: Boolean) = "$value${if (safeCall) "?" else ""}.toList()"
            }
            else -> null
        }

        override fun findDeclaredCast(from: TypeInfo, to: TypeInfo): Any? =
            if (from.fqName == ACCOUNT.fqName && to.fqName == STRING.fqName) "declared" else null

        override fun embeddedClass(property: PropertyInfo) =
            classes[property.type.fqName]?.let { ClassInfo(property.type.fqName, it) }
    }

    companion object {

        private val INT = TypeInfo("kotlin.Int")
        private val LONG = TypeInfo("kotlin.Long")
        private val STRING = TypeInfo("kotlin.String")
        private val LIST = TypeInfo("kotlin.collections.List")
        private val SET = TypeInfo("kotlin.collections.Set")
        private val ACCOUNT = TypeInfo("test.Account")
        private val PROFILE = TypeInfo("test.Profile")

        private fun TypeInfo.nullable() = withNullability(true)

        private fun source(
            name: String,
            type: TypeInfo,
            aliases: List<String> = emptyList(),
            isGetter: Boolean = false,
            rules: MemberRules? = null,
            declaresNullSubstitute: Boolean = false
        ) = PropertyInfo(
            name,
            type,
            aliases = aliases,
            isGetter = isGetter,
            rules = rules,
            declaresNullSubstitute = declaresNullSubstitute
        )

        private fun source(name: String, type: () -> TypeInfo) = PropertyInfo(name, type)

        private fun ctor(
            name: String,
            type: TypeInfo,
            hasDefault: Boolean = false,
            declaresNullSubstitute: Boolean = false
        ) = PropertyInfo(
            name,
            type,
            isCtorParam = true,
            hasDefault = hasDefault,
            declaresNullSubstitute = declaresNullSubstitute
        )

        private fun ctor(name: String, type: () -> TypeInfo) = PropertyInfo(name, type, isCtorParam = true)

        private fun body(name: String, type: TypeInfo, settable: Boolean = true) =
            PropertyInfo(name, type, hasPublicSetter = settable)

        @JvmStatic
        fun priority() = listOf(
            Case(
                "same name and type is read directly",
                source = listOf(source("id", INT)),
                destination = listOf(ctor("id", INT)),
                expected = "id <- id"
            ),
            Case(
                "an explicit value wins over a same-named source and over the other rules",
                source = listOf(source("id", INT)),
                destination = listOf(ctor("id", INT)),
                overrides = mapOf("id" to Override(explicit = "resolver", converter = "converter", ignore = true)),
                expected = "id <- <explicit>"
            ),
            Case(
                "an explicit value as fallback loses to a source",
                source = listOf(source("id", INT)),
                destination = listOf(ctor("id", INT), ctor("name", STRING)),
                overrides = mapOf("id" to Override(explicit = "resolver"), "name" to Override(explicit = "resolver")),
                config = MappingConfig(explicitAsFallback = true),
                expected = "id <- id\nname <- <explicit>"
            ),
            Case(
                "ignore wins over a same-named source",
                source = listOf(source("id", INT)),
                destination = listOf(ctor("id", INT, hasDefault = true)),
                overrides = mapOf("id" to Override(ignore = true)),
                expected = "id <- <default>"
            ),
            Case(
                "ignore needs a default value",
                source = listOf(source("id", INT)),
                destination = listOf(ctor("id", INT), body("name", STRING)),
                overrides = mapOf("id" to Override(ignore = true), "name" to Override(ignore = true)),
                expected = "id <- <unresolved>\nname <- <default>",
                diagnostics = listOf("IgnoredWithoutDefault")
            ),
            Case(
                "a converter wins over a null substitute and takes the source as it is",
                source = listOf(source("id", STRING.nullable())),
                destination = listOf(ctor("id", INT)),
                overrides = mapOf("id" to Override(converter = "converter", nullSubstitute = "resolver")),
                expected = "id <- <convert>(id)"
            ),
            Case(
                "rules of the source property are used when the slot has none",
                source = listOf(
                    source("id", STRING, rules = Override(converter = "converter")),
                    source("name", STRING, rules = Override(converter = "converter"))
                ),
                destination = listOf(ctor("id", INT), ctor("name", STRING.nullable())),
                overrides = mapOf("name" to Override(nullSubstitute = "resolver")),
                expected = "id <- <convert>(id)\nname <- name ?: <substitute>",
                diagnostics = listOf("RedundantNullSubstitute")
            ),
            Case(
                "constructor slots are planned before body slots; body slots without a setter are left out",
                source = listOf(source("id", INT), source("name", STRING), source("age", INT)),
                destination = listOf(body("age", INT), body("name", STRING, settable = false), ctor("id", INT)),
                expected = "id <- id\nage <- age"
            )
        )

        @JvmStatic
        fun nullability() = listOf(
            Case(
                "a nullable source fits a nullable slot",
                source = listOf(source("id", INT.nullable())),
                destination = listOf(ctor("id", INT.nullable())),
                expected = "id <- id"
            ),
            Case(
                "a nullable source does not fit a non-null slot",
                source = listOf(source("id", INT.nullable())),
                destination = listOf(ctor("id", INT)),
                expected = "id <- <unresolved>",
                diagnostics = listOf("NotNullAssertionNotAllowed")
            ),
            Case(
                "a not-null assertion is used when it is allowed",
                source = listOf(source("id", INT.nullable())),
                destination = listOf(ctor("id", INT)),
                config = MappingConfig(allowNotNullAssertion = true),
                expected = "id <- id!!"
            ),
            Case(
                "a null substitute covers a nullable source",
                source = listOf(source("id", INT.nullable())),
                destination = listOf(ctor("id", INT)),
                overrides = mapOf("id" to Override(nullSubstitute = "resolver")),
                expected = "id <- id ?: <substitute>"
            ),
            Case(
                "a null substitute on a source which is never null is redundant",
                source = listOf(source("id", INT)),
                destination = listOf(ctor("id", INT)),
                overrides = mapOf("id" to Override(nullSubstitute = "resolver")),
                expected = "id <- id ?: <substitute>",
                diagnostics = listOf("RedundantNullSubstitute")
            ),
            Case(
                "a declared null substitute which does not apply still allows the assertion",
                source = listOf(source("id", INT.nullable()), source("age", INT.nullable(), declaresNullSubstitute = true)),
                destination = listOf(ctor("id", INT, declaresNullSubstitute = true), ctor("age", INT)),
                expected = "id <- id!!\nage <- age!!"
            ),
            Case(
                "auto cast being off is reported before the nullability",
                source = listOf(source("id", INT.nullable())),
                destination = listOf(ctor("id", INT)),
                config = MappingConfig(tryAutoCast = false, allowNotNullAssertion = true),
                expected = "id <- <unresolved>",
                diagnostics = listOf("AutoCastDisabled")
            )
        )

        @JvmStatic
        fun autoCast() = listOf(
            Case(
                "another type is converted with to<Type>()",
                source = listOf(source("id", INT), source("age", STRING)),
                destination = listOf(ctor("id", STRING), ctor("age", LONG)),
                expected = "id <- id.toString()\nage <- age.toLong()"
            ),
            Case(
                "auto cast can be turned off",
                source = listOf(source("id", INT)),
                destination = listOf(ctor("id", STRING)),
                config = MappingConfig(tryAutoCast = false),
                expected = "id <- <unresolved>",
                diagnostics = listOf("AutoCastDisabled")
            ),
            Case(
                "a nullable source is converted with a safe call for a nullable slot",
                source = listOf(source("id", INT.nullable())),
                destination = listOf(ctor("id", STRING.nullable())),
                expected = "id <- id?.toString()"
            ),
            Case(
                "a nullable source is asserted before the conversion for a non-null slot",
                source = listOf(source("id", INT.nullable())),
                destination = listOf(ctor("id", STRING)),
                config = MappingConfig(allowNotNullAssertion = true),
                expected = "id <- id!!.toString()"
            ),
            Case(
                "a nullable source is converted with a safe call before a null substitute",
                source = listOf(source("id", INT.nullable())),
                destination = listOf(ctor("id", STRING)),
                overrides = mapOf("id" to Override(nullSubstitute = "resolver")),
                expected = "id <- id?.toString() ?: <substitute>"
            ),
            Case(
                "a cast function replaces the default name; an empty name keeps it",
                source = listOf(source("id", INT), source("age", INT)),
                destination = listOf(ctor("id", STRING), ctor("age", STRING)),
                overrides = mapOf(
                    "id" to Override(castFunction = CastFunction("test.casts", "asText")),
                    "age" to Override(castFunction = CastFunction("test.casts"))
                ),
                expected = "id <- id.asText()\nage <- age.toString()"
            ),
            Case(
                "a frontend cast wins over the conversion function",
                source = listOf(source("tags", LIST)),
                destination = listOf(ctor("tags", SET)),
                expected = "tags <- <cast>(tags)"
            ),
            Case(
                "a frontend cast which can describe itself is shown as it is applied",
                source = listOf(source("tags", SET), source("names", SET.nullable()), source("ids", SET.nullable())),
                destination = listOf(ctor("tags", LIST), ctor("names", LIST.nullable()), ctor("ids", LIST)),
                config = MappingConfig(allowNotNullAssertion = true),
                expected = "tags <- tags.toList()\nnames <- names?.toList()\nids <- ids!!.toList()"
            ),
            Case(
                "a frontend cast is applied through a safe call before a null substitute",
                source = listOf(source("tags", SET.nullable())),
                destination = listOf(ctor("tags", LIST)),
                overrides = mapOf("tags" to Override(nullSubstitute = "resolver")),
                expected = "tags <- tags?.toList() ?: <substitute>"
            ),
            Case(
                "a frontend cast reads a nullable embedded source as the conversion function does",
                source = listOf(source("account", ACCOUNT.nullable())),
                destination = listOf(ctor("tags", LIST.nullable()), ctor("names", LIST)),
                embedded = listOf("account"),
                classes = mapOf(ACCOUNT.fqName to listOf(source("tags", SET), source("names", SET))),
                config = MappingConfig(allowNotNullAssertion = true),
                expected = "tags <- account?.tags?.toList()\nnames <- account!!.names.toList()"
            ),
            Case(
                "a declared cast wins over the conversion function and works when auto cast is off",
                source = listOf(source("account", ACCOUNT), source("owner", ACCOUNT.nullable()), source("id", INT)),
                destination = listOf(ctor("account", STRING), ctor("owner", STRING.nullable()), ctor("id", STRING)),
                config = MappingConfig(tryAutoCast = false),
                expected = "account <- <cast>(account)\nowner <- <cast>(owner)\nid <- <unresolved>",
                diagnostics = listOf("AutoCastDisabled")
            ),
            Case(
                "a declared cast needs a nullable source to be allowed as any other cast does",
                source = listOf(source("account", ACCOUNT.nullable())),
                destination = listOf(ctor("account", STRING)),
                expected = "account <- <unresolved>",
                diagnostics = listOf("NotNullAssertionNotAllowed")
            ),
            Case(
                "a frontend cast is not asked when the types fit",
                source = listOf(source("tags", LIST)),
                destination = listOf(ctor("tags", LIST)),
                expected = "tags <- tags"
            )
        )

        @JvmStatic
        fun embedded() = listOf(
            Case(
                "a property of an embedded source is found by name",
                source = listOf(source("account", ACCOUNT)),
                destination = listOf(ctor("name", STRING)),
                embedded = listOf("account"),
                classes = mapOf(ACCOUNT.fqName to listOf(source("name", STRING))),
                expected = "name <- account.name"
            ),
            Case(
                "a direct property wins over an embedded one",
                source = listOf(source("account", ACCOUNT), source("name", STRING)),
                destination = listOf(ctor("name", STRING)),
                embedded = listOf("account"),
                classes = mapOf(ACCOUNT.fqName to listOf(source("name", STRING))),
                expected = "name <- name"
            ),
            Case(
                "only the first nested level is searched",
                source = listOf(source("profile", PROFILE)),
                destination = listOf(ctor("name", STRING)),
                embedded = listOf("profile"),
                classes = mapOf(
                    PROFILE.fqName to listOf(source("account", ACCOUNT)),
                    ACCOUNT.fqName to listOf(source("name", STRING))
                ),
                expected = "name <- <unresolved>",
                diagnostics = listOf("NoMapping")
            ),
            Case(
                "two embedded candidates need an explicit mapping",
                source = listOf(source("account", ACCOUNT), source("profile", PROFILE)),
                destination = listOf(ctor("name", STRING), ctor("id", INT)),
                embedded = listOf("account", "profile"),
                classes = mapOf(
                    ACCOUNT.fqName to listOf(source("name", STRING), source("id", INT)),
                    PROFILE.fqName to listOf(source("name", STRING))
                ),
                expected = "name <- <unresolved>\nid <- account.id",
                diagnostics = listOf("AmbiguousEmbeddedSource")
            ),
            Case(
                "an explicit value resolves the ambiguity",
                source = listOf(source("account", ACCOUNT), source("profile", PROFILE)),
                destination = listOf(ctor("name", STRING)),
                embedded = listOf("account", "profile"),
                overrides = mapOf("name" to Override(explicit = "resolver")),
                classes = mapOf(
                    ACCOUNT.fqName to listOf(source("name", STRING)),
                    PROFILE.fqName to listOf(source("name", STRING))
                ),
                expected = "name <- <explicit>"
            ),
            Case(
                "a nullable embedded source makes its properties nullable",
                source = listOf(source("account", ACCOUNT.nullable())),
                destination = listOf(ctor("name", STRING.nullable()), ctor("id", INT), ctor("age", STRING)),
                embedded = listOf("account"),
                overrides = mapOf(
                    "id" to Override(nullSubstitute = "resolver"),
                    "age" to Override(nullSubstitute = "resolver")
                ),
                classes = mapOf(
                    ACCOUNT.fqName to listOf(source("name", STRING), source("id", INT), source("age", INT))
                ),
                expected = "name <- account?.name\n" +
                        "id <- account?.id ?: <substitute>\n" +
                        "age <- account?.age?.toString() ?: <substitute>"
            ),
            Case(
                "a nullable embedded source needs a null substitute for a non-null slot",
                source = listOf(source("account", ACCOUNT.nullable())),
                destination = listOf(ctor("name", STRING)),
                embedded = listOf("account"),
                classes = mapOf(ACCOUNT.fqName to listOf(source("name", STRING))),
                expected = "name <- <unresolved>",
                diagnostics = listOf("NotNullAssertionNotAllowed")
            ),
            Case(
                "a nullable embedded source is asserted when it is allowed",
                source = listOf(source("account", ACCOUNT.nullable())),
                destination = listOf(ctor("name", STRING), ctor("id", INT)),
                embedded = listOf("account"),
                config = MappingConfig(allowNotNullAssertion = true),
                classes = mapOf(ACCOUNT.fqName to listOf(source("name", STRING), source("id", INT.nullable()))),
                expected = "name <- account!!.name\nid <- account!!.id!!"
            ),
            Case(
                "an embedded source has to exist",
                source = listOf(source("id", INT)),
                destination = listOf(ctor("id", INT)),
                embedded = listOf("account"),
                expected = "id <- id",
                diagnostics = listOf("EmbeddedSourceMissing")
            ),
            Case(
                "an embedded source has to be a property of a class type",
                source = listOf(source("account", ACCOUNT, isGetter = true), source("id", INT)),
                destination = listOf(ctor("id", INT)),
                embedded = listOf("account", "id"),
                expected = "id <- id",
                diagnostics = listOf("EmbeddedSourceNotProperty", "EmbeddedSourceNotClass")
            ),
            Case(
                "an embedded source is found by its alias and read by its name",
                source = listOf(source("account", ACCOUNT, aliases = listOf("owner"))),
                destination = listOf(ctor("name", STRING)),
                embedded = listOf("owner"),
                classes = mapOf(ACCOUNT.fqName to listOf(source("name", STRING))),
                expected = "name <- account.name"
            )
        )

        @JvmStatic
        fun defaults() = listOf(
            Case(
                "a constructor slot without a source is an error, even with a default value",
                source = emptyList(),
                destination = listOf(ctor("id", INT, hasDefault = true)),
                expected = "id <- <unresolved>",
                diagnostics = listOf("NoMapping")
            ),
            Case(
                "a default value is used when constructor defaults are on",
                source = emptyList(),
                destination = listOf(ctor("id", INT, hasDefault = true), ctor("name", STRING)),
                config = MappingConfig(useConstructorDefaults = true),
                expected = "id <- <default>\nname <- <unresolved>",
                diagnostics = listOf("NoMapping")
            ),
            Case(
                "a source wins over a default value",
                source = listOf(source("id", INT)),
                destination = listOf(ctor("id", INT, hasDefault = true)),
                config = MappingConfig(useConstructorDefaults = true),
                expected = "id <- id"
            ),
            Case(
                "a body slot without a source keeps its initializer",
                source = emptyList(),
                destination = listOf(body("id", INT)),
                expected = "id <- <default>"
            ),
            Case(
                "an explicit value fills a slot without a source",
                source = emptyList(),
                destination = listOf(ctor("id", INT), body("name", STRING)),
                overrides = mapOf("id" to Override(explicit = "resolver"), "name" to Override(explicit = "resolver")),
                expected = "id <- <explicit>\nname <- <explicit>"
            )
        )

        @JvmStatic
        fun sourceNames() = listOf(
            Case(
                "a source name of the slot points to another source property",
                source = listOf(source("userId", INT)),
                destination = listOf(ctor("id", INT)),
                overrides = mapOf("id" to Override(sourceName = "userId")),
                expected = "id <- userId"
            ),
            Case(
                "a missing source name is an error for a constructor slot and skips a body slot",
                source = emptyList(),
                destination = listOf(ctor("id", INT), body("name", STRING)),
                overrides = mapOf("id" to Override(sourceName = "userId"), "name" to Override(sourceName = "title")),
                expected = "id <- <unresolved>\nname <- <default>",
                diagnostics = listOf("NoMapping")
            ),
            Case(
                "strict overrides report a missing source for every rule that needs it",
                source = emptyList(),
                destination = listOf(ctor("id", INT, hasDefault = true), body("name", STRING), body("age", INT)),
                overrides = mapOf(
                    "id" to Override(sourceName = "userId"),
                    "name" to Override(nullSubstitute = "resolver"),
                    "age" to Override(castOptions = "options")
                ),
                config = MappingConfig(useConstructorDefaults = true, strictOverrides = true),
                expected = "id <- <unresolved>\nname <- <unresolved>\nage <- <unresolved>",
                diagnostics = listOf("NoSourceForRule", "NoSourceForRule", "NoSourceForRule")
            ),
            Case(
                "a source property answers to its aliases and is read by its name",
                source = listOf(source("userId", INT, aliases = listOf("id", "key"))),
                destination = listOf(ctor("id", INT), ctor("key", INT), ctor("userId", INT)),
                expected = "id <- userId\nkey <- userId\nuserId <- userId"
            ),
            Case(
                "two source properties with the same name are an error; the first one is used",
                source = listOf(source("id", INT), source("userId", STRING, aliases = listOf("id"))),
                destination = listOf(ctor("id", INT)),
                expected = "id <- id",
                diagnostics = listOf("DuplicateSourceName")
            ),
            Case(
                "a getter wins over a property with the same name",
                source = listOf(source("id", STRING, isGetter = true), source("id", INT)),
                destination = listOf(ctor("id", INT)),
                expected = "id <- id.toInt()"
            )
        )
    }
}
