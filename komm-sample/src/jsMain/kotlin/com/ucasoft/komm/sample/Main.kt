package com.ucasoft.komm.sample

import kotlinx.browser.document

fun main () {
    document.body!!.innerText = listOf(
        SourceObject().toDestinationObject(),
        EmbeddedSourceObject(EmbeddedDetails(1L, "Main"), "Embedded sample").toEmbeddedDestinationObject(),
        toBuilderDestinationObject(SourceObject()),
        embeddedToDestinationObject(EmbeddedSourceObject(EmbeddedDetails(2L, "Builder"), "Embedded sample")),
        toConversionDestinationObject(ConversionSourceObject()),
        toOrderDto(Order())
    ).joinToString(separator = "\n")
}
