package com.ucasoft.komm.sample

import com.ucasoft.komm.sample.exposed.database.DbModel
import com.ucasoft.komm.sample.exposed.toBuilderDtoModel
import com.ucasoft.komm.sample.other.toThirdDestinationObject
import org.jetbrains.exposed.v1.core.ResultRow
import java.util.*

fun main() {
    val source = SourceObject()
    val destination = source.toJvmDestinationObject()
    println(destination)
    println(source.toSecondDestinationObject())
    println(source.toThirdDestinationObject())
    println(EmbeddedSourceObject(EmbeddedDetails(1L, "Main"), "Embedded sample").toEmbeddedDestinationObject())

    println(toBuilderDestinationObject(source))
    println(embeddedToDestinationObject(EmbeddedSourceObject(EmbeddedDetails(2L, "Builder"), "Embedded sample")))
    println(toConversionDestinationObject(ConversionSourceObject()))
    println(toOrderDto(Order()))
    println(toBuilderDtoModel(ResultRow.createAndFillValues(mapOf(DbModel.id to 1, DbModel.user to "user", DbModel.age to 30))))
    val c = Currency.getInstance(Locale.US)
    println(c.toExCurrency())
}
