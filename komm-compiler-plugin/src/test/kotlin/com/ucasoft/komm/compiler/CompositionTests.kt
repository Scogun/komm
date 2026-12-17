package com.ucasoft.komm.compiler

import com.tschuchort.compiletesting.KotlinCompilation
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test

/** Mappers made of other mappers: the functions of `use(...)` convert values and elements of collections. */
internal class CompositionTests : MapperCompilationTests() {

    @Test
    fun mapsReadmeExample() {
        run(
            """
            data class Address(val city: String)
            data class Line(val product: String, val count: Int)
            data class Order(val id: Int, val address: Address, val billing: Address?, val lines: List<Line>)

            data class AddressDto(val city: String)
            data class LineDto(val product: String, val count: String)
            data class OrderDto(val id: Int, val address: AddressDto, val billing: AddressDto?, val lines: List<LineDto>)

            val toAddress = mapper<Address, AddressDto>()
            val toLine = mapper<Line, LineDto>()
            val toOrder = mapper<Order, OrderDto> {
                use(toAddress, toLine)
            }

            fun run() = toOrder(Order(1, Address("Berlin"), null, listOf(Line("tea", 2), Line("cup", 1))))
            """
        ).toString().shouldBe(
            "OrderDto(id=1, address=AddressDto(city=Berlin), billing=null, " +
                    "lines=[LineDto(product=tea, count=2), LineDto(product=cup, count=1)])"
        )
    }

    @Test
    fun makesPropertyOfWholeSourceWithMapperInFrom() {
        run(
            """
            data class Operation(val id: Int, val amount: Int, val category: String)
            data class Expense(val amount: Int, val category: String)
            data class Transaction(val id: Int, val expense: Expense)

            val toExpense = mapper<Operation, Expense>()
            val toTransaction = mapper<Operation, Transaction> {
                Transaction::expense from { toExpense(it) }
            }

            fun run() = toTransaction(Operation(1, 20, "food"))
            """
        ).toString().shouldBe("Transaction(id=1, expense=Expense(amount=20, category=food))")
    }

    @Test
    fun convertsValuesWhichCanBeNull() {
        run(
            """
            data class Address(val city: String)
            data class AddressDto(val city: String)
            data class Source(val home: Address?, val work: Address?, val post: Address?, val other: Address)
            data class Destination(val home: AddressDto?, val work: AddressDto, val post: AddressDto, val other: AddressDto?)

            val toAddress = mapper<Address, AddressDto>()
            val toDestination = mapper<Source, Destination>(allowNotNullAssertion = true) {
                use(toAddress)
                Destination::work ifNull { AddressDto("none") }
            }

            fun run() = listOf(
                toDestination(Source(null, null, Address("c"), Address("d"))),
                toDestination(Source(Address("a"), Address("b"), Address("c"), Address("d")))
            )
            """
        ).toString().shouldBe(
            "[Destination(home=null, work=AddressDto(city=none), post=AddressDto(city=c), other=AddressDto(city=d)), " +
                    "Destination(home=AddressDto(city=a), work=AddressDto(city=b), post=AddressDto(city=c), other=AddressDto(city=d))]"
        )
    }

    @Test
    fun nullWhichCanNotBeConvertedFails() {
        fails(
            """
            data class Address(val city: String)
            data class AddressDto(val city: String)
            data class Source(val home: Address?)
            data class Destination(val home: AddressDto)

            val toAddress = mapper<Address, AddressDto>()
            val toDestination = mapper<Source, Destination> {
                use(toAddress)
            }
            """,
            "'home' can be null, but 'home' can not. Add ifNull { ... } to the rule of 'home' or set allowNotNullAssertion = true.",
            "mapper<Source, Destination>"
        )
    }

    @Test
    fun convertsElementsOfCollections() {
        run(
            """
            data class Line(val count: Int)
            data class LineDto(val count: Int)
            data class Source(
                val lines: List<Line>,
                val unique: List<Line>,
                val optional: List<Line?>?,
                val nested: List<Set<Line>>,
                val asserted: List<Line?>
            )
            data class Destination(
                val lines: MutableList<LineDto>,
                val unique: Set<LineDto>,
                val optional: List<LineDto?>?,
                val nested: Set<List<LineDto>>,
                val asserted: List<LineDto>
            )

            val toLine = mapper<Line, LineDto>()
            val toDestination = mapper<Source, Destination>(allowNotNullAssertion = true) {
                use(toLine)
            }

            fun run() = toDestination(
                Source(listOf(Line(1)), listOf(Line(2), Line(2)), listOf(Line(3), null), listOf(setOf(Line(4))), listOf(Line(5)))
            )
            """
        ).toString().shouldBe(
            "Destination(lines=[LineDto(count=1)], unique=[LineDto(count=2)], optional=[LineDto(count=3), null], " +
                    "nested=[[LineDto(count=4)]], asserted=[LineDto(count=5)])"
        )
    }

    @Test
    fun givesContextToFunctionsWhichTakeIt() {
        run(
            """
            class Rates(val rate: Int)
            data class Price(val amount: Int)
            data class PriceDto(val amount: Int)
            data class Fee(val amount: Int)
            data class FeeDto(val amount: Int)
            data class Tax(val amount: Int)
            data class TaxDto(val amount: Int)
            data class Source(val price: Price, val fees: List<Fee>, val tax: Tax)
            data class Destination(val price: PriceDto, val fees: List<FeeDto>, val tax: TaxDto)

            val toPrice = mapper<Price, PriceDto, Rates> {
                PriceDto::amount from { it.amount * rate }
            }
            val toFee: Rates.(Fee) -> FeeDto = { FeeDto(it.amount + rate) }
            val toTax: (Tax, Any) -> TaxDto = { tax, context -> TaxDto(tax.amount + (context as Rates).rate) }
            val toDestination = mapper<Source, Destination, Rates> {
                use(toPrice, toFee, toTax)
            }

            fun run() = toDestination(Source(Price(2), listOf(Fee(1), Fee(2)), Tax(5)), Rates(10))
            """
        ).toString().shouldBe(
            "Destination(price=PriceDto(amount=20), fees=[FeeDto(amount=11), FeeDto(amount=12)], tax=TaxDto(amount=15))"
        )
    }

    @Test
    fun takesAnyFunction() {
        run(
            """
            data class Address(val city: String)
            data class AddressDto(val city: String)
            data class Line(val count: Int)
            data class LineDto(val count: Int)
            data class Tag(val name: String)
            data class Source(val address: Address, val lines: List<Line>, val tag: Tag, val codes: List<Int>)
            data class Destination(val address: AddressDto, val lines: List<LineDto>, val tag: String?, val codes: List<String>)

            fun toAddress(address: Address) = AddressDto(address.city.uppercase())

            class Mappers(private val factor: Int) {
                fun toLine(line: Line) = LineDto(line.count * factor)
            }

            fun run(): Any {
                val mappers = Mappers(3)
                val toDestination = mapper<Source, Destination> {
                    use(::toAddress, mappers::toLine, { tag: Tag -> tag.name.takeIf { it.isNotEmpty() } }, mapper<Int, String> { })
                }
                return toDestination(Source(Address("Berlin"), listOf(Line(2)), Tag(""), listOf(7)))
            }
            """.replace("mapper<Int, String> { }", "{ code: Int -> \"#\$code\" }")
        ).toString().shouldBe("Destination(address=AddressDto(city=BERLIN), lines=[LineDto(count=6)], tag=null, codes=[#7])")
    }

    @Test
    fun usedFunctionWinsOverConversionsOfPlugin() {
        run(
            """
            enum class Side { UP, DOWN }
            enum class Direction { UP, DOWN }
            data class Source(val side: Side, val sides: List<Side>, val id: Int)
            data class Destination(val side: Direction, val sides: Set<Direction>, val id: String)

            val opposite: (Side) -> Direction = { if (it == Side.UP) Direction.DOWN else Direction.UP }
            val toDestination = mapper<Source, Destination> {
                use(opposite, { id: Int -> "#" + id })
            }

            fun run() = toDestination(Source(Side.UP, listOf(Side.DOWN), 7))
            """
        ).toString().shouldBe("Destination(side=DOWN, sides=[UP], id=#7)")
    }

    @Test
    fun usesFunctionsWhenAutoCastIsOff() {
        run(
            """
            data class Line(val count: Int)
            data class LineDto(val count: Int)
            data class Source(val line: Line, val lines: List<Line>)
            data class Destination(val line: LineDto, val lines: Set<LineDto>)

            val toLine = mapper<Line, LineDto>()
            val toDestination = mapper<Source, Destination>(tryAutoCast = false) {
                use(toLine)
            }

            fun run() = toDestination(Source(Line(1), listOf(Line(2))))
            """
        ).toString().shouldBe("Destination(line=LineDto(count=1), lines=[LineDto(count=2)])")
    }

    @Test
    fun autoCastOffStillStopsOtherConversions() {
        fails(
            """
            data class Line(val count: Int)
            data class LineDto(val count: Int)
            data class Source(val line: Line, val ids: List<Int>)
            data class Destination(val line: LineDto, val ids: Set<Int>)

            val toLine = mapper<Line, LineDto>()
            val toDestination = mapper<Source, Destination>(tryAutoCast = false) {
                use(toLine)
            }
            """,
            "'ids' (kotlin.collections.List<kotlin.Int>) does not fit 'ids' (kotlin.collections.Set<kotlin.Int>) " +
                    "and tryAutoCast is off. Add a rule: Destination::ids from { ... }.",
            "mapper<Source, Destination>"
        )
    }

    @Test
    fun mapsRecursiveClasses() {
        run(
            """
            data class Node(val name: String, val parent: Node?, val children: List<Node>)
            data class NodeDto(val name: String, val parent: NodeDto?, val children: List<NodeDto>)

            val toNode: (Node) -> NodeDto = mapper {
                use(toNode)
            }

            fun run() = toNode(Node("b", Node("a", null, emptyList()), listOf(Node("c", null, emptyList()))))
            """
        ).toString().shouldBe(
            "NodeDto(name=b, parent=NodeDto(name=a, parent=null, children=[]), children=[NodeDto(name=c, parent=null, children=[])])"
        )
    }

    @Test
    fun usesMapperDeclaredLater() {
        run(
            """
            data class Address(val city: String)
            data class AddressDto(val city: String)
            data class Source(val address: Address)
            data class Destination(val address: AddressDto)

            val toDestination = mapper<Source, Destination> {
                use(toAddress)
            }
            val toAddress = mapper<Address, AddressDto>()

            fun run() = toDestination(Source(Address("Berlin")))
            """
        ).toString().shouldBe("Destination(address=AddressDto(city=Berlin))")
    }

    @Test
    fun takesFunctionOnceForCallOfMapper() {
        run(
            """
            data class Line(val count: Int)
            data class LineDto(val count: Int)
            data class Source(val first: Line, val lines: List<Line>)
            data class Destination(val first: LineDto, val lines: List<LineDto>)

            var taken = 0

            fun getMapper(): (Line) -> LineDto {
                taken++
                return mapper<Line, LineDto>()
            }

            val toDestination = mapper<Source, Destination> {
                use(getMapper())
            }

            fun run(): Any {
                val before = taken
                val result = toDestination(Source(Line(1), listOf(Line(2), Line(3))))
                return "${'$'}before ${'$'}taken ${'$'}result"
            }
            """
        ).toString().shouldBe("0 1 Destination(first=LineDto(count=1), lines=[LineDto(count=2), LineDto(count=3)])")
    }

    @Test
    fun severalFunctionsForOneConversionFail() {
        fails(
            """
            data class Line(val count: Int)
            data class LineDto(val count: Int)
            data class Source(val lines: List<Line>)
            data class Destination(val lines: List<LineDto>)

            val toLine = mapper<Line, LineDto>()
            val toOtherLine = mapper<Line, LineDto>()
            val toDestination = mapper<Source, Destination> {
                use(toLine, toOtherLine)
            }
            """,
            "'lines' (kotlin.collections.List<test.Line>) does not fit 'lines' (kotlin.collections.List<test.LineDto>): " +
                    "more than one function of use(...) converts test.Line to test.LineDto (toLine, toOtherLine). " +
                    "Add a rule: Destination::lines from { ... }.",
            "mapper<Source, Destination>"
        )
    }

    @Test
    fun functionWhichConvertsNothingGivesWarning() {
        val result = compile(
            """
            data class Line(val count: Int)
            data class LineDto(val count: Int)
            data class Source(val line: Line, val id: Int)
            data class Destination(val line: LineDto, val id: Int)

            val toLine = mapper<Line, LineDto>()
            val toDestination = mapper<Source, Destination> {
                use(toLine, { id: Int -> id.toString() })
            }
            """
        )

        result.exitCode.shouldBe(KotlinCompilation.ExitCode.OK)
        result.messages.shouldContain("KOMM: <function 2> of use(...) converts nothing.")
        result.messages.shouldContain("Test.kt:13:")
        result.messages.shouldNotContain("toLine of use(...)")
    }

    @Test
    fun functionOfOtherShapeFails() {
        fails(
            """
            data class Source(val id: Int)
            data class Destination(val id: String)

            val toDestination = mapper<Source, Destination> {
                use({ a: Int, b: Int, c: Int -> "" })
            }
            """,
            "A function of use(...) has to take a value, or a value and the context of the mapper: " +
                    "(Value) -> Result or (Value, Context) -> Result.",
            "use("
        )
    }

    @Test
    fun functionWithOtherContextFails() {
        val result = compile(
            """
            class Rates(val rate: Int)
            data class Price(val amount: Int)
            data class PriceDto(val amount: Int)
            data class Source(val price: Price)
            data class Destination(val price: PriceDto)

            val toPrice = mapper<Price, PriceDto, Rates>()
            val toDestination = mapper<Source, Destination, String> {
                use(toPrice)
            }
            """
        )

        result.exitCode.shouldBe(KotlinCompilation.ExitCode.COMPILATION_ERROR)
        result.messages.shouldContain("Test.kt:14:21 KOMM: toPrice takes a context of test.Rates, but the context of the mapper is kotlin.String.")
        // The property which the function converts gets no error of its own.
        result.messages.shouldNotContain("does not fit")
    }

    @Test
    fun functionWithContextInMapperWithoutContextFails() {
        fails(
            """
            class Rates(val rate: Int)
            data class Price(val amount: Int)
            data class PriceDto(val amount: Int)
            data class Source(val price: Price)
            data class Destination(val price: PriceDto)

            val toPrice = mapper<Price, PriceDto, Rates>()
            val toDestination = mapper<Source, Destination> {
                use(toPrice)
            }
            """,
            "toPrice takes a context of test.Rates, but the mapper has no context.",
            "use("
        )
    }

    @Test
    fun spreadFunctionsFail() {
        fails(
            """
            data class Source(val id: Int)
            data class Destination(val id: String)

            val functions = arrayOf<Function<*>>({ id: Int -> id.toString() })
            val toDestination = mapper<Source, Destination> {
                use(*functions)
            }
            """,
            "The functions of use(...) have to be given one by one, without *.",
            "use("
        )
    }

    @Test
    fun printsUsedFunctionsWhenDumpIsOn() {
        val result = compile(
            """
            class Rates(val rate: Int)
            data class Line(val count: Int)
            data class LineDto(val count: Int)
            data class Price(val amount: Int)
            data class PriceDto(val amount: Int)
            data class Source(val line: Line, val last: Line?, val lines: List<Line?>, val price: Price, val fee: Price)
            data class Destination(val line: LineDto, val last: LineDto?, val lines: Set<LineDto?>, val price: PriceDto, val fee: String)

            val toLine = mapper<Line, LineDto>()
            val toPrice = mapper<Price, PriceDto, Rates>()
            val toFee: Rates.(Price) -> String = { (it.amount * rate).toString() }
            val toDestination = mapper<Source, Destination, Rates> {
                use(toLine, toPrice, toFee)
            }
            """,
            dump = true
        )

        (
            """
            KOMM: mapper Source -> Destination
              line <- toLine(line)
              last <- last?.let { toLine(it) }
              lines <- lines.map { it?.let { toLine(it) } }.toSet()
              price <- toPrice(price, context)
              fee <- toFee(context, fee)
            """.trimIndent() in result.messages.replace("\r\n", "\n")
        ).shouldBe(true)
    }
}
