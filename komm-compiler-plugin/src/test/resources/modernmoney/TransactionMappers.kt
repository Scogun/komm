package modernmoney

import com.ucasoft.komm.dsl.mapper
import kotlin.math.roundToInt
import kotlin.time.Instant

// The same mappings with the builder DSL. They need neither the annotations of the model,
// nor the converter and resolver classes of Transaction.kt.

val toAccountCurrency = mapper<AccountCurrencyWithCurrency, AccountCurrency> {
    embedded(AccountCurrencyWithCurrency::accountCurrency)
}

val dbToTransaction = mapper<DbTransaction, Transaction, TransactionMapContext> {
    Transaction::expenseAccount from { account(it.expenseCurrencyId) }
    Transaction::expenseAccountCurrency from { accountCurrencies[it.expenseCurrencyId] }
    Transaction::incomeAccount from { account(it.incomeCurrencyId) }
    Transaction::incomeAccountCurrency from { accountCurrencies[it.incomeCurrencyId] }
    Transaction::payee from { payees[it.payeeId] }
    Transaction::category from { categories[it.categoryId] }
}

val importToTransaction = mapper<ImportTransaction, Transaction, ImportTransactionMapContext> {
    Transaction::dateTime from { Instant.fromEpochMilliseconds(it.date) }
    Transaction::expenseAccountCurrency from { accountCurrency(it.expenseAmount) }
    Transaction::expenseAmount from { it.expenseAmount?.value?.roundToCents() }
    Transaction::incomeAccountCurrency from { accountCurrency(it.incomeAmount) }
    Transaction::incomeAmount from { it.incomeAmount?.value?.roundToCents() }
    Transaction::payee from { payees.firstOrNull { payee -> payee.id == it.payeeId?.toLong() } }
    Transaction::payeeCurrencyCode from { it.payeeAmount?.payeeCurrencyCode }
    Transaction::payeeAmount from { it.payeeAmount?.payeeAmount?.roundToCents() }
    Transaction::category from { categories.firstOrNull { category -> category.id == it.categoryId?.toLong() } }
}

private fun TransactionMapContext.account(accountCurrencyId: Long?) =
    accounts[accountCurrencies[accountCurrencyId]?.accountId]

private fun ImportTransactionMapContext.accountCurrency(amount: ImportAccountAmount?) =
    currencies.firstOrNull { it.id == amount?.accountCurrencyId }?.let { currency ->
        accountCurrencies
            .first { it.accountCurrency.accountId == currency.accountId.toLong() && it.accountCurrency.currencyCode == currency.currencyCode.trim() }
            .let(toAccountCurrency)
    }

private fun Double.roundToCents() = times(100).roundToInt().div(100.0)
