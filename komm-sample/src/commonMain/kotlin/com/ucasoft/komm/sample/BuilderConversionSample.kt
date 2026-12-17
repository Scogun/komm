package com.ucasoft.komm.sample

import com.ucasoft.komm.dsl.mapper

enum class SourceDirection { UP, DOWN, LEFT, RIGHT }

enum class DestinationDirection { UP, DOWN, OTHER }

data class ConversionSourceObject(
    val direction: SourceDirection = SourceDirection.LEFT,
    val previous: SourceDirection? = null,
    val ids: List<Int> = listOf(1, 2, 2),
    val tags: List<String> = listOf("a", "b"),
    val codes: String = "3;4"
)

data class ConversionDestinationObject(
    val direction: DestinationDirection,
    val previous: DestinationDirection,
    val ids: Set<String>,
    val tags: String,
    val codes: MutableList<Int>
)

/** The compiler plugin converts enums and collections by itself: it needs no plugins for that. */
val toConversionDestinationObject = mapper<ConversionSourceObject, ConversionDestinationObject> {
    ConversionDestinationObject::direction ifUnknown { DestinationDirection.OTHER }
    ConversionDestinationObject::previous ifNull { DestinationDirection.UP } ifUnknown { DestinationDirection.OTHER }
    ConversionDestinationObject::codes delimiter ";"
}
