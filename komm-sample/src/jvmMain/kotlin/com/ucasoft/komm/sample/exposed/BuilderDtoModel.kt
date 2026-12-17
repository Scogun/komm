package com.ucasoft.komm.sample.exposed

import com.ucasoft.komm.dsl.exposed.rowMapper
import com.ucasoft.komm.sample.exposed.database.DbModel

data class BuilderDtoModel(val id: Int, val name: String, val age: Long)

/** The Exposed plugin of the compiler plugin: the columns of the table are read from a row. */
val toBuilderDtoModel = rowMapper<DbModel, BuilderDtoModel> {
    BuilderDtoModel::name from DbModel::user
}
