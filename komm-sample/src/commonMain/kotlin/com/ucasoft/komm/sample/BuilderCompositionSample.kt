package com.ucasoft.komm.sample

import com.ucasoft.komm.dsl.mapper

data class OrderAddress(val city: String = "Berlin")

data class OrderLine(val product: String = "tea", val count: Int = 2)

data class Order(
    val id: Int = 1,
    val address: OrderAddress = OrderAddress(),
    val billing: OrderAddress? = null,
    val lines: List<OrderLine> = listOf(OrderLine(), OrderLine("cup", 1))
)

data class OrderAddressDto(val city: String)

data class OrderLineDto(val product: String, val count: String)

data class OrderDto(
    val id: Int,
    val address: OrderAddressDto,
    val billing: OrderAddressDto?,
    val lines: List<OrderLineDto>
)

val toOrderAddressDto = mapper<OrderAddress, OrderAddressDto>()

val toOrderLineDto = mapper<OrderLine, OrderLineDto>()

/** A mapper made of other mappers: they convert the values and the elements of collections which do not fit. */
val toOrderDto = mapper<Order, OrderDto> {
    use(toOrderAddressDto, toOrderLineDto)
}
