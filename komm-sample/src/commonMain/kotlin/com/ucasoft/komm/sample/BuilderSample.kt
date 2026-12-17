package com.ucasoft.komm.sample

import com.ucasoft.komm.dsl.mapper

data class BuilderDestinationObject(
    val id: Int,
    val intToString: String,
    val stringToInt: Int,
    val name: String,
    val nullable: Int,
    val price: String,
    val note: String = "default"
)

/** The builder DSL of the compiler plugin: the mapping is declared apart from the classes. */
val toBuilderDestinationObject = mapper<SourceObject, BuilderDestinationObject> {
    BuilderDestinationObject::name from SourceObject::userName
    BuilderDestinationObject::nullable ifNull { -1 }
    BuilderDestinationObject::price from { "${it.cost} ${it.currency}" }
}

val embeddedToDestinationObject = mapper<EmbeddedSourceObject, EmbeddedDestinationObject> {
    embedded(EmbeddedSourceObject::details)
}
