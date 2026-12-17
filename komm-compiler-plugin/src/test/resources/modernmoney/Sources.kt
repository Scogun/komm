package modernmoney

import kotlin.time.Instant

// The sources of the ModernMoney mappings (https://github.com/UCASoft/ModernMoney), without Room and UI details.

data class DbTransaction(
    val id: Long = 0L,
    val dateTime: Instant,
    val expenseCurrencyId: Long? = null,
    val expenseAmount: Double? = null,
    val incomeCurrencyId: Long? = null,
    val incomeAmount: Double? = null,
    val payeeId: Long? = null,
    val payeeCurrencyCode: String? = null,
    val payeeAmount: Double? = null,
    val categoryId: Long? = null,
    val locationId: Long? = null,
    val comment: String? = null
)

data class DbAccountCurrency(
    val id: Long = 0L,
    val accountId: Long,
    val currencyCode: String
)

data class Currency(
    val name: String,
    val code: String,
    val symbol: String
)

data class AccountCurrencyWithCurrency(
    val accountCurrency: DbAccountCurrency,
    val currency: Currency
)

data class ImportTransaction(
    val date: Long,
    val expenseAmount: ImportAccountAmount?,
    val incomeAmount: ImportAccountAmount?,
    val payeeId: String?,
    val payeeAmount: ImportPayeeAmount?,
    val categoryId: String?,
    val comment: String?
)

data class ImportAccountAmount(
    val accountCurrencyId: String,
    val value: Double
)

data class ImportPayeeAmount(
    val payeeCurrencyCode: String,
    val payeeAmount: Double
)

data class ImportAccountCurrency(
    val id: String,
    val accountId: String,
    val currencyCode: String
)
