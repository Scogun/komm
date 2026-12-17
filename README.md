# Kotlin Object Multiplatform Mapper (KOMM)

The **Kotlin Object Multiplatform Mapper** provides you a possibility to generate (via [KSP](https://github.com/google/ksp)) extension function to map one object to another.

[![Quality Gate Status](https://sonarcloud.io/api/project_badges/measure?project=Scogun_komm&metric=alert_status)](https://sonarcloud.io/summary/new_code?id=Scogun_komm)
[![Code Smells](https://sonarcloud.io/api/project_badges/measure?project=Scogun_komm&metric=code_smells)](https://sonarcloud.io/summary/new_code?id=Scogun_komm)
[![Lines of Code](https://sonarcloud.io/api/project_badges/measure?project=Scogun_komm&metric=ncloc)](https://sonarcloud.io/summary/new_code?id=Scogun_komm)  
![GitHub](https://img.shields.io/github/license/Scogun/komm?color=blue)  
![Publish workflow](https://github.com/Scogun/komm/actions/workflows/publish.yml/badge.svg)
[![Maven Central](https://img.shields.io/maven-central/v/com.ucasoft.komm/komm-annotations?label=KOMM-Annotations&color=blue)](https://search.maven.org/artifact/com.ucasoft.komm/komm-annotations)
[![Maven Central](https://img.shields.io/maven-central/v/com.ucasoft.komm/komm-processor?label=KOMM-Processоr&color=blue)](https://search.maven.org/artifact/com.ucasoft.komm/komm-processor)
[![Maven Central](https://img.shields.io/maven-central/v/com.ucasoft.komm/komm-plugins-iterable?label=KOMM-Plugins-Iterable&color=blue)](https://search.maven.org/artifact/com.ucasoft.komm/komm-plugins-iterable)
---
* [Features](#features)
* [Supported targets](#supported-targets)
* [Default plugins](#default-plugins)
* [Usage](#usage)
  * [Add](#add-with-gradle)
    * [JVM project](#jvm-project)
    * [Multiplatform project](#multiplatform-project)
  * [Simple mapping](#simple-mapping)
  * [Context](#use-context)
  * [Configuration](#mapping-configuration)
    * [Disable AutoCast](#disable-autocast)
    * [Change Convert Function Name](#change-convert-function-name)
    * [Nullable Context](#nullable-context)
  * [@MapFunction](#mapfunction-annotation)
  * [@MapName](#mapname-annotation)
  * [@MapEmbedded](#mapembedded-annotation)
  * [@MapConvert](#use-converter)
  * [@MapDefault](#use-resolver)
  * [@MapTargetDefault](#class-level-target-default)
  * [@NullSubstitute](#use-nullsubstitute)
    * [Allow Not-Null Assertion](#mapping-configuration-1)
  * [Multi Sources](#multi-sources-support)
* [Plugins](#plugins)
  * [Iterable Plugin - Collections Mapping](#iterable-plugin---collections-mapping)
    * [Add](#add-with-gradle-1)
      * [JVM project](#jvm-project-1)
      * [Multiplatform project](#multiplatform-project-1)
    * [Allow NotNullAssertion](#allow-notnullassertion)
    * [NullSubstitute](#nullsubstitute)
  * [Exposed Plugin - ResultRow Mapping](#exposed-plugin---resultrow-mapping)
    * [Add](#add-with-gradle-2)
    * [Usage](#usage-1)
  * [Enum Plugin](#enum-plugin)
    * [Add](#add-with-gradle-3)
      * [JVM project](#jvm-project-3)
      * [Multiplatform project](#multiplatform-project-2)
    * [Usage](#usage-2)
* [Builder DSL (compiler plugin)](#builder-dsl-compiler-plugin)
  * [Add](#add-with-gradle-4)
  * [Usage](#usage-3)
  * [Rules](#rules)
  * [Type conversions](#type-conversions)
  * [Mapper composition](#mapper-composition)
  * [Exposed - ResultRow Mapping](#exposed---resultrow-mapping)
  * [Plugins of the compiler plugin](#plugins-of-the-compiler-plugin)
  * [Limitations](#limitations)
---

## Features
* Supports KSP Multiplatform
* Maps as constructor parameters as well as public properties with setter
* Supports properties' types cast
* Supports Java objects get* functions
* Supports multi-source classes with separated configurations
* Has next properties annotations:
  * Specify mapping from property with different name
  * Specify a converter to map data from source unusual way
  * Specify a top-level extension function for property casting
  * Specify a resolver to map default values into properties
  * Specify target property default values from class-level annotations
  * Specify null substitute to map nullable properties into not-nullable
* Support extension via plugins

## Supported targets
* JVM
* JavaScript
* Linux
* Windows (mingwX64)
* macOS
* iOS

## Default plugins
* Iterable Plugin:
  * Support collections mapping with different types of elements
* Exposed Plugin:
  * Support mapping from Exposed Table Object (ResultRow)
* Enum Plugin:
  * Support Enum mapping with default value annotation

## Usage
### Add with Gradle
Add KOMM annotations and the KSP processor to the project where mapper functions should be generated.

#### JVM Project
Use this setup for a single-target JVM project that runs KOMM through KSP.

```kotlin
plugins {
    id("com.google.devtools.ksp") version "2.3.9"
}

val kommVersion = "0.81.7"

dependencies {
    implementation("com.ucasoft.komm:komm-annotations:$kommVersion")
    ksp("com.ucasoft.komm:komm-processor:$kommVersion")
}
```
#### Multiplatform Project
Use this setup for Kotlin Multiplatform projects, adding the KOMM processor to every KSP target you generate for.

```kotlin
plugins {
    id("com.google.devtools.ksp") version "2.3.9"
}

val kommVersion = "0.81.7"

kotlin {
    jvm {
        withJava()
    }
    js(IR) {
        nodejs()
    }
    // Add other platforms
    sourceSets {
        val commonMain by getting {
            dependencies {
                implementation("com.ucasoft.komm:komm-annotations:$kommVersion")
            }
        }
        val jvmMain by getting
        val jsMain by getting
        // Init other sourceSets
    }
}

dependencies {
    add("kspJvm", "com.ucasoft.komm:komm-processor:$kommVersion")
    add("kspJs", "com.ucasoft.komm:komm-processor:$kommVersion")
    // Add other platforms like `kspAndroidNativeX64`, `kspLinuxX64`, `kspMingwX64` etc.
}
```

### Simple Mapping
Use simple mapping when source and destination properties can be matched by name and converted automatically.

#### Classes declaration
Declare the source and destination models, then annotate either side to request a mapper between them.

```kotlin
class SourceObject {

    val id = 150

    val intToString = 300

    val stringToInt = "250"
}

@KOMMMap(from = [SourceObject::class])
data class DestinationObject(
    val id: Int,
    val stringToInt: Int
) {
    var intToString: String = ""
}
```
or
```kotlin
@KOMMMap(to = [DestinationObject::class])
class SourceObject {

    val id = 150

    val intToString = 300

    val stringToInt = "250"
}

data class DestinationObject(
    val id: Int,
    val stringToInt: Int
) {
    var intToString: String = ""
}
```
#### Generated extension function
KOMM generates an extension function that copies matching properties and casts compatible values.

```kotlin
fun SourceObject.toDestinationObject(): DestinationObject = DestinationObject(
    id = id,
    stringToInt = stringToInt.toInt()
).also { 
    it.intToString = intToString.toString()
}
```

### Use Context
Use mapping context when destination members depend on data that is not part of the source object, such as lookup tables produced by other flows.

#### Context declaration
Define a context object to carry extra data that is needed while building the destination model.

```kotlin
data class TransactionMapContext(
    val accounts: Map<Long, Account>,
    val accountCurrencies: Map<Long, AccountCurrency>,
    val categories: Map<Long, Category>
)
```
#### Classes declaration
Attach the context type to the mapping so the generated function requires that context argument.

```kotlin
@KOMMMap(from = [DbTransaction::class], context = TransactionMapContext::class)
data class Transaction(
    //...
)
```
#### Generated extension function
The generated mapper receives the context as a `kommContext` parameter.

```kotlin
fun DbTransaction.toTransaction(kommContext: TransactionMapContext): Transaction = Transaction(
    //...
)
```
The context is a snapshot. Combine reactive inputs before mapping, then build a fresh context whenever any dependency emits.
```kotlin
combine(transactions, accountCurrencies, categories, accounts) { items, currencies, cats, accs ->
    val context = TransactionMapContext(accs, currencies, cats)
    items.map { it.toTransaction(context) }
}
```

### Mapping Configuration
Use mapping configuration to tune generated function names, automatic casts, and context handling.

#### Disable AutoCast
Set `tryAutoCast = false` when incompatible property types should fail generation unless a converter is provided.

###### Classes declaration
```kotlin
@KOMMMap(
    from = [SourceObject::class],
    config = MapConfiguration(
        tryAutoCast = false
    )
)
data class DestinationObject(
    val id: Int,
    val stringToInt: Int
) {
    var intToString: String = ""
}
```
###### Generation result
```console
e: [ksp] com.ucasoft.komm.processor.exceptions.KOMMCastException: AutoCast is turned off! You have to use @MapConvert annotation to cast (stringToInt: Int) from (stringToInt: String)
```
#### Change Convert Function Name
Set `convertFunctionName` when the generated extension should use a custom function name.

###### Classes declaration
```kotlin
@KOMMMap(
    from = [SourceObject::class],
    config = MapConfiguration(
        convertFunctionName = "convertToDestination"
    )
)
data class DestinationObject(
    val id: Int,
    val stringToInt: Int
) {
    var intToString: String = ""
}
```
###### Generated extension function
```kotlin
fun SourceObject.convertToDestination(): DestinationObject = DestinationObject(
    id = id,
    stringToInt = stringToInt.toInt()
).also { 
    it.intToString = intToString.toString()
}
```
#### Nullable Context
Set `nullableContext = true` when a mapping context should be optional at the mapping function boundary.
KOMM generates a nullable context parameter with a default `null` value.
If a context-aware converter or resolver is used, the generated mapper checks that the context was provided before calling it.

###### Classes declaration
```kotlin
@KOMMMap(
    from = [SourceObject::class],
    context = SourceMapContext::class,
    config = MapConfiguration(
        nullableContext = true
    )
)
data class DestinationObject(
    val id: Int
)
```
###### Generated extension function
```kotlin
fun SourceObject.toDestinationObject(kommContext: SourceMapContext? = null): DestinationObject = DestinationObject(
    id = id
)
```

### @MapFunction annotation
Use `@MapFunction` when the automatic `toType()` cast should call a top-level extension function from another package.
KOMM imports the function and keeps extension-call syntax in generated code.

#### Function declaration
Declare the extension function that KOMM should call for the custom property conversion.

```kotlin
fun ByteArray.toImageBitmap(): ImageBitmap = //...
```
#### Classes declaration
Annotate the target property with the package and optional name of the conversion function.

```kotlin
data class SourceObject(
    val logo: ByteArray?
)

@KOMMMap(from = [SourceObject::class])
data class DestinationObject(
    @MapFunction(packageName = "com.test.converters")
    val logo: ImageBitmap?
)
```
or specify the function name explicitly:
```kotlin
@MapFunction(
    packageName = "com.test.converters",
    name = "toImageBitmap"
)
```
#### Generated extension function
The generated mapper imports and calls the configured extension function.

```kotlin
import com.test.converters.toImageBitmap

fun SourceObject.toDestinationObject(): DestinationObject = DestinationObject(
    logo = logo?.toImageBitmap()
)
```

### @MapName annotation
Use `@MapName` to connect properties whose names differ between the source and destination models.

#### Classes declaration
Use `@MapName` when a source and destination property represent the same value with different names.

```kotlin
class SourceObject {
    //...
    val userName = "user"
}

@KOMMMap(from = [SourceObject::class])
data class DestinationObject(
    //...
    @MapName("userName")
    val name: String
) {
    var intToString: String = ""
}
```
or
```kotlin
@KOMMMap(to = [DestinationObject::class])
class SourceObject {
    //...
    @MapName("name")
    val userName = "user"
}

data class DestinationObject(
    //...
    val name: String
) {
    var intToString: String = ""
}
```
#### Generated extension function
The generated mapper reads from the configured source property name.

```kotlin
fun SourceObject.toDestinationObject(): DestinationObject = DestinationObject(
    //...
    name = userName
).also { 
    it.intToString = intToString.toString()
}
```

### @MapEmbedded annotation
Use `@MapEmbedded` when several destination properties should be mapped from the same nested source property.
KOMM checks only the first nested level. Direct source properties have priority over embedded properties.
If two embedded properties can provide the same destination property, generation fails and the mapping should be made explicit.

#### Classes declaration
Mark the nested source property that should contribute values to the destination model.

```kotlin
data class Account(
    val id: Long,
    val name: String
)

data class AccountWithCurrencies(
    val account: Account,
    val currencies: List<AccountCurrency>
)

@KOMMMap(from = [AccountWithCurrencies::class])
@MapEmbedded("account")
data class AccountDto(
    val name: String,
    val currencies: List<AccountCurrencyDto>
) {
    var id: Long = 0L
}
```
#### Generated extension function
The generated mapper reads destination values from both direct and embedded source properties.

```kotlin
fun AccountWithCurrencies.toAccountDto(): AccountDto = AccountDto(
    name = account.name,
    currencies = currencies.map { it.toAccountCurrencyDto() }
).also {
    it.id = account.id
}
```
#### Nullable embedded source
When the embedded source is nullable, use defaults or substitutes for destination properties that cannot be null.

```kotlin
data class AccountWithCurrencies(
    val account: Account?,
    val currencies: List<AccountCurrency>
)

@KOMMMap(from = [AccountWithCurrencies::class])
@MapEmbedded("account")
data class AccountDto(
    @NullSubstitute(MapDefault(StringResolver::class))
    val name: String,
    val currencies: List<AccountCurrencyDto>
)
```
#### Generated extension function
The generated mapper safely accesses the nullable embedded property and falls back to the configured default.

```kotlin
fun AccountWithCurrencies.toAccountDto(): AccountDto = AccountDto(
    name = account?.name ?: StringResolver(null).resolve(),
    currencies = currencies.map { it.toAccountCurrencyDto() }
)
```

### Use Converter
Use converters for property mapping that needs custom transformation logic.

#### Converter declaration
Create a converter when a property needs custom logic that depends on the source object.

```kotlin
class CostConverter(source: SourceObject) : KOMMConverter<SourceObject, Double, DestinationObject, String>(source) {

    override fun convert(sourceMember: Double) = "$sourceMember ${source.currency}"
}
```
#### Classes declaration
Apply `@MapConvert` to constructor or mutable properties that should use the converter.

```kotlin
class SourceObject {
    //...
    val cost = 499.99
}

@KOMMMap(from = [SourceObject::class])
data class DestinationObject(
    //...
    @MapConvert<SourceObject, DestinationObject, CostConverter>(CostConverter::class)
    val cost: String
) {
    //...
    @MapConvert<SourceObject, DestinationObject, CostConverter>(CostConverter::class, "cost")
    var otherCost: String = ""
}
```
#### Generated extension function
The generated mapper instantiates the converter and calls it for each annotated property.

```kotlin
fun SourceObject.toDestinationObject(): DestinationObject = DestinationObject(
    //...
    cost = CostConverter(this).convert(cost)
).also { 
    //...
    it.otherCost = CostConverter(this).convert(cost)
}
```
`@MapConvert` can also use a context-aware converter when the mapping has `KOMMMap.context`.

```kotlin
data class AccountMapContext(
    val banks: Map<Long, Bank>
)

class BankConverter(
    source: FullAccount,
    context: AccountMapContext
) : KOMMContextConverter<FullAccount, Long?, AccountMapContext, Account, Bank?>(source, context) {

    override fun convert(sourceMember: Long?): Bank? =
        sourceMember?.let(context.banks::get)
}
```
#### Classes declaration
Use a context-aware converter when the conversion also needs values from `KOMMMap.context`.

```kotlin
@KOMMMap(from = [FullAccount::class], context = AccountMapContext::class)
data class Account(
    //...
    @MapConvert<FullAccount, Account, BankConverter>(BankConverter::class, "bankId")
    val bank: Bank?
)
```
#### Generated extension function
The generated mapper passes both the source object and mapping context to the converter.

```kotlin
fun FullAccount.toAccount(kommContext: AccountMapContext): Account = Account(
    //...
    bank = BankConverter(this, kommContext).convert(bankId)
)
```

### Use Resolver
Use resolvers to provide destination values that cannot be read directly from the source object.

#### Resolver declaration
Create a resolver when a destination value should be supplied instead of read from the source.

```kotlin
class DateResolver(destination: DestinationObject?) : KOMMResolver<DestinationObject, Date>(destination) {
    
    override fun resolve(): Date = Date.from(Instant.now())
}
```
#### Classes declaration
Apply `@MapDefault` to properties that should be resolved during mapper generation.

```kotlin
@KOMMMap(from = [SourceObject::class])
data class DestinationObject(
    //...
    @MapDefault<DateResolver>(DateResolver::class)
    val activeDate: Date
) {
    //...
    @MapDefault<DateResolver>(DateResolver::class)
    var otherDate: Date = Date.from(Instant.now())
}
```
#### Generated extension function
The generated mapper calls the resolver while constructing or updating the destination.

```kotlin
fun SourceObject.toDestinationObject(): DestinationObject = DestinationObject(
    //...
    activeDate = DateResolver(null).resolve()
).also { 
    //...
    it.otherDate = DateResolver(it).resolve()
}
```
`@MapDefault` can also use a context-aware resolver when the mapping has `KOMMMap.context`.
```kotlin
data class TransactionMapContext(
  val accounts: Map<Long, Account>,
  val accountCurrencies: Map<Long, AccountCurrency>,
  val categories: Map<Long, Category>
)

class FallbackAccountResolver(
    destination: Transaction?,
    context: TransactionMapContext
) : KOMMContextResolver<TransactionMapContext, Transaction, Account?>(destination, context) {

    override fun resolve(): Account? {
        return context.accounts.values.firstOrNull()
    }
}
```
#### Classes declaration
Use a context-aware resolver when the default value depends on `KOMMMap.context`.

```kotlin
@KOMMMap(from = [DbTransaction::class], context = TransactionMapContext::class)
data class Transaction(
    //...
    @MapDefault<FallbackAccountResolver>(FallbackAccountResolver::class)
    val expenseAccount: Account?
)
```
#### Generated extension function
The generated mapper passes the mapping context into the resolver.

```kotlin
fun DbTransaction.toTransaction(kommContext: TransactionMapContext): Transaction = Transaction(
    //... 
    expenseAccount = FallbackAccountResolver(null, kommContext).resolve()
)
```

### Class-level target default
Use `@MapTargetDefault` when a target property needs `@MapDefault`, but the target class cannot be annotated.
This is useful for `to` mappings into external models.

#### Classes declaration
Declare the source mapping and class-level default metadata for the external target property.

```kotlin
data class AccountCardMapContext(val accountId: Long)

class AccountIdResolver(
    destination: DbAccountCard?,
    context: AccountCardMapContext
) : KOMMContextResolver<AccountCardMapContext, DbAccountCard, Long>(destination, context) {

    override fun resolve(): Long = context.accountId
}

@KOMMMap(to = [DbAccountCard::class], context = AccountCardMapContext::class)
@MapTargetDefault(
    name = "accountId",
    default = MapDefault(AccountIdResolver::class),
    `for` = [DbAccountCard::class]
)
data class AccountCard(
    val id: Long,
    val type: String,
    val number: String
)
```
#### Generated extension function
The generated mapper resolves the target default while creating the external model.

```kotlin
fun AccountCard.toDbAccountCard(kommContext: AccountCardMapContext): DbAccountCard = DbAccountCard(
    id = id,
    accountId = AccountIdResolver(null, kommContext).resolve(),
    type = type,
    number = number
)
```
### Use NullSubstitute
Use null substitutes to map nullable source values into non-null destination properties.

#### Mapping configuration
Enable not-null assertions only when nullable source values are expected to be present at runtime.

###### Classes declaration
```kotlin
@KOMMMap(
    from = [SourceObject::class],
    config = MapConfiguration(
      allowNotNullAssertion = true
    )
)
data class DestinationObject(
    val id: Int
)
data class SourceObject(
    val id: Int?
)
```
###### Generated extension function
```kotlin
fun SourceObject.toDestinationObject(): DestinationObject = DestinationObject(
    id = id!!
)
```
###### Otherwise
```console
e: [ksp] com.ucasoft.komm.processor.exceptions.KOMMCastException: Auto Not-Null Assertion is not allowed! You have to use @NullSubstitute annotation for id property.
```
#### Resolver declaration
Define the fallback value provider used when the nullable source property is `null`.

```kotlin
class IntResolver(destination: DestinationObject?): KOMMResolver<DestinationObject, Int>(destination) {

    override fun resolve() = 1
}
```
#### Classes declaration Map From
Place `@NullSubstitute` on destination properties for mappings declared with `from`.

```kotlin
@KOMMMap(
    from = [SourceObject::class]
)
data class DestinationObject(
    @NullSubstitute(MapDefault(IntResolver::class))
    val id: Int
) {
    @NullSubstitute(MapDefault(IntResolver::class), "id")
    var otherId: Int = 0
}
```
#### Generated extension function for Map From
The generated mapper uses the source value when present and falls back to the resolver when it is `null`.

```kotlin
fun SourceObject.toDestinationObject(): DestinationObject = DestinationObject(
    id = id ?: IntResolver(null).resolve()
).also {
    it.otherId = id ?: IntResolver(it).resolve()
}
```
#### Classes declaration Map To
Place `@NullSubstitute` on source properties for mappings declared with `to`.

```kotlin
@KOMMMap(
    to = [DestinationObject::class]
)
data class SourceObject(
    @NullSubstitute(MapDefault(IntResolver::class))
    val id: Int?
) 
```
#### Generated extension function for Map To
The generated mapper applies the substitute while creating the configured target type.

```kotlin
fun SourceObject.toDestinationObject(): DestinationObject = DestinationObject(
    id = id ?: IntResolver(null).resolve()
)
```
### Multi Sources Support
Use multi-source mappings when the same destination type should be generated from more than one source type.

#### Classes declaration
Configure each source type separately when one destination can be mapped from multiple models.

```kotlin
@KOMMMap(
    from = [FirstSourceObject::class, SecondSourceObject::class]
)
data class DestinationObject(
    @NullSubstitute(MapDefault(IntResolver::class), [FirstSourceObject::class])
    @MapName("userId", [SecondSourceObject::class])
    val id: Int
) {
    @NullSubstitute(MapDefault(IntResolver::class), "id", [FirstSourceObject::class])
    var otherId: Int = 0
}

data class FirstSourceObject(
  val id: Int?
)

data class SecondSourceObject(
    val userId: Int
)
```
in case, different sources should be configured different:
```kotlin
@KOMMMap(
    from = [FirstSourceObject::class],
    config = MapConfiguration(
        allowNotNullAssertion = true
    )
)
@KOMMMap(
    from = [SecondSourceObject::class]
)
data class DestinationObject(
  @NullSubstitute(MapDefault(IntResolver::class), [FirstSourceObject::class])
  @MapName("userId", [SecondSourceObject::class])
  val id: Int
) {
  @NullSubstitute(MapDefault(IntResolver::class), "id", [FirstSourceObject::class])
  var otherId: Int = 0
}
```
#### Generated extension functions
KOMM generates one extension function per configured source type.

```kotlin
fun FirstSourceObject.toDestinationObject(): DestinationObject = DestinationObject(
    id = id ?: IntResolver(null).resolve()
).also {
    it.otherId = id ?: IntResolver(it).resolve()
}

fun SecondSourceObject.toDestinationObject(): DestinationObject = DestinationObject(
  id = userId
)
```

## Plugins

### Iterable Plugin - Collections Mapping
Use the iterable plugin to map collection properties while converting their element types.

#### Add with Gradle
Add the iterable plugin alongside the KOMM processor for every target that needs collection mapping.

###### JVM Project
```kotlin
plugins {
    id("com.google.devtools.ksp") version "2.3.9"
}

val kommVersion = "0.81.7"

dependencies {
    implementation("com.ucasoft.komm:komm-annotations:$kommVersion")
    ksp("com.ucasoft.komm:komm-processor:$kommVersion")
    ksp("com.ucasoft.komm:komm-plugins-iterable:$kommVersion")
}
```
###### Multiplatform Project
```kotlin
plugins {
    id("com.google.devtools.ksp") version "2.3.9"
}

val kommVersion = "0.81.7"

//...

dependencies {
    add("kspJvm", "com.ucasoft.komm:komm-plugins-iterable:$kommVersion")
    add("kspJvm", "com.ucasoft.komm:komm-processor:$kommVersion")
    add("kspJs", "com.ucasoft.komm:komm-plugins-iterable:$kommVersion")
    add("kspJs", "com.ucasoft.komm:komm-processor:$kommVersion")
    // Add other platforms like `kspAndroidNativeX64`, `kspLinuxX64`, `kspMingwX64` etc.
}
```
#### Allow NotNullAssertion
Allow not-null assertions when a nullable collection should be treated as present before element mapping.

###### Classes declaration
```kotlin
class SourceObject {
    val intList: List<Int>? = listOf(1, 2, 3)
}

@KOMMMap(from = [SourceObject::class], config = MapConfiguration(allowNotNullAssertion = true))
data class DestinationObject(
    @MapName("intList")
    val stringList: MutableList<String>
)
```
###### Generated extension function
```kotlin
public fun SourceObject.toDestinationObject(): DestinationObject = DestinationObject(
	stringList = intList!!.map { it.toString() }.toMutableList()
)
```
#### NullSubstitute
Use `@NullSubstitute` when a nullable collection should fall back to a resolver.

###### Classes declaration
```kotlin
class SourceObject {
    val intList: List<Int>? = listOf(1, 2, 3)
}

@KOMMMap(from = [SourceObject::class])
data class DestinationObject(
    @NullSubstitute(MapDefault(StringListResolver::class), "intList")
    val stringList: MutableList<String>
)
```
###### Generated extension function
```kotlin
public fun SourceObject.toDestinationObject(): DestinationObject = DestinationObject(
	stringList = intList?.map { it.toString() }?.toMutableList() ?: StringListResolver(null).resolve()
)
```

### Exposed Plugin - ResultRow Mapping
Use the Exposed plugin to generate mappers from database `ResultRow` values.

#### Add with Gradle
Add the Exposed plugin to JVM projects that map `ResultRow` values into application models.

###### JVM Project
```kotlin
plugins {
    id("com.google.devtools.ksp") version "2.3.9"
}

val kommVersion = "0.81.7"

dependencies {
    implementation("com.ucasoft.komm:komm-annotations:$kommVersion")
    ksp("com.ucasoft.komm:komm-processor:$kommVersion")
    ksp("com.ucasoft.komm:komm-plugins-exposed:$kommVersion")
}
```
#### Usage
Annotate a destination model with an Exposed table source to generate a `ResultRow` mapper.

###### Classes declaration
```kotlin
object SourceObject: Table() {
    val id = integer("id").autoIncrement()
    val name = varchar("name", 255)
    val age = integer("age")

    override val primaryKey = PrimaryKey(id)
}

@KOMMMap(from = [SourceObject::class])
data class DestinationObject(
    val id: Int,
    val name: String,
    val age: Int
)
```
###### Generated extension function
```kotlin
public fun ResultRow.toDestinationObject(): DestinationObject = DestinationObject(
    id = this[SourceObject.id],
    name = this[SourceObject.name],
    age = this[SourceObject.age]
)
```

### Enum Plugin
Use the enum plugin to map enum properties by constant names and configured fallbacks.

#### Add with Gradle
Add the enum plugin alongside the KOMM processor for targets that map enum properties.

###### JVM Project
```kotlin
plugins {
    id("com.google.devtools.ksp") version "2.3.9"
}

val kommVersion = "0.81.7"

dependencies {
    implementation("com.ucasoft.komm:komm-annotations:$kommVersion")
    ksp("com.ucasoft.komm:komm-processor:$kommVersion")
    ksp("com.ucasoft.komm:komm-plugins-enum:$kommVersion")
}
```
###### Multiplatform Project
```kotlin
plugins {
    id("com.google.devtools.ksp") version "2.3.9"
}

val kommVersion = "0.81.7"

//...

dependencies {
    add("kspJvm", "com.ucasoft.komm:komm-plugins-enum:$kommVersion")
    add("kspJvm", "com.ucasoft.komm:komm-processor:$kommVersion")
    add("kspJs", "com.ucasoft.komm:komm-plugins-enum:$kommVersion")
    add("kspJs", "com.ucasoft.komm:komm-processor:$kommVersion")
    // Add other platforms like `kspAndroidNativeX64`, `kspLinuxX64`, `kspMingwX64` etc.
}
```

#### Usage
Use the enum plugin to map enum constants by name and optionally provide fallback behavior.

##### Default
###### Classes declaration
```kotlin
enum class SourceEnum {
    UP, 
    DOWN,
    LEFT,
    RIGHT
}

data class SourceObject(
    val direction: SourceEnum
)

@KOMMMap(from = [SourceObject::class])
data class DestinationObject(
    val direction: DestinationObject.DestinationEnum
) {
    enum class DestinationEnum {
        UP,
        DOWN,
        OTHER
    }
}
```

###### Generated extension function
```kotlin
fun SourceObject.toDestinationObject(): toDestinationObject = toDestinationObject(
	direction = DestinationObject.DestinationEnum.valueOf(direction.name)
)
```

##### NullSubstitute
###### Classes declaration
```kotlin
data class SourceObject(
    val direction: SourceEnum?
)

@KOMMMap(from = [SourceObject::class])
data class DestinationObject(
    @NullSubstitute(MapDefault(DirectionResolver::class))
    val direction: DestinationObject.DestinationEnum
)

class DirectionResolver(destination: DestinationEnum?) : KOMMResolver<DestinationEnum, DestinationObject.DestinationEnum>(destination) {
  override fun resolve() = DestinationObject.DestinationEnum.OTHER
}
```

###### Generated extension function
```kotlin
fun SourceObject.toDestinationObject(): toDestinationObject = toDestinationObject(
	direction = (if (direction != null) DestinationObject.DestinationEnum.valueOf(direction.name) else null)
	  ?: DirectionResolver(null).resolve()
)
```


##### Default Value
###### Classes declaration
```kotlin
data class SourceObject(
    val direction: SourceEnum?
)

@KOMMMap(from = [SourceObject::class])
data class DestinationObject(
    @NullSubstitute(MapDefault(DirectionResolver::class))
    @KOMMEnum("OTHER")
    val direction: DestinationObject.DestinationEnum
)

class DirectionResolver(destination: DestinationEnum?) : KOMMResolver<DestinationEnum, DestinationObject.DestinationEnum>(destination) {
  override fun resolve() = DestinationObject.DestinationEnum.OTHER
}
```

###### Generated extension function
```kotlin
fun SourceObject.toDestinationObject(): toDestinationObject = toDestinationObject(
	direction = (if (direction != null) DestinationObject.DestinationEnum.valueOf(if
    (DestinationObject.DestinationEnum.entries.any { it.name == direction.name }) direction.name else "OTHER")
    else null) ?: DirectionResolver(null).resolve()
)
```

## Builder DSL (compiler plugin)
Annotations get hard to read when a class is mapped from several sources or needs many converters.
The builder DSL declares a mapping apart from the classes: a Kotlin compiler plugin replaces every `mapper { }` call with the mapping function.
It follows the same rules as the annotations (name matching, type cast, embedded sources, null substitutes), and both can be used in one project.
Enums and collections are converted without any plugins.

The compiler plugin is experimental and works with Kotlin **2.4.0** only: a compiler plugin has to be built for the exact version of the compiler.

### Add with Gradle
The Gradle plugin adds the compiler plugin and the `komm-dsl` library to JVM and Multiplatform projects.

```kotlin
plugins {
    id("com.ucasoft.komm") version "0.81.7"
}

komm {
    // Print where every property of each mapper comes from (run Gradle with --info to see it)
    dump.set(true)
    // Map rows of Exposed tables with rowMapper (see below)
    exposed.set(true)
}
```

### Usage
#### Classes declaration
```kotlin
data class SourceObject(
    val id: Int?,
    val userName: String,
    val count: Int,
    val categoryId: Long,
    val details: Details
)

data class Details(val description: String)

data class DestinationObject(
    val id: Int,
    val name: String,
    val count: String,
    val category: Category?,
    val description: String,
    val comment: String = ""
)

class Lookup(val categories: Map<Long, Category>)
```
#### Mapper declaration
```kotlin
val toDestinationObject = mapper<SourceObject, DestinationObject, Lookup> {
    DestinationObject::id ifNull { -1 }
    DestinationObject::name from SourceObject::userName
    DestinationObject::category from { categories[it.categoryId] }
    embedded(SourceObject::details)
}

val destination = toDestinationObject(source, Lookup(categories))
```
The result is a plain function: `(SourceObject, Lookup) -> DestinationObject`. Without a context it is `mapper<SourceObject, DestinationObject> { }` and `(SourceObject) -> DestinationObject`.

### Rules
Every constructor parameter and every public mutable property of the destination gets its value from the first rule which fits:

| Rule | Meaning | Annotation |
|---|---|---|
| `Destination::a from { ... }` | Always computed. `this` is the context, `it` is the source | `@MapConvert`, `@MapDefault` |
| `Destination::a from Source::b` | Taken from a source property with another name | `@MapName` |
| `Destination::a ifNull { ... }` | Computed only when the source property is null. It can follow `from Source::b` | `@NullSubstitute` |
| `ignore(Destination::a)` | Left to its default value or initializer | |
| `use(toB, toC)` | Values which do not fit a property are converted by the given functions, see [Mapper composition](#mapper-composition) | |
| | Same-named property of the source (Java getters are accepted) | |
| `embedded(Source::b)` | Same-named property of an embedded source. A property of the source itself wins | `@MapEmbedded` |
| | A constructor parameter without a source keeps its default value | |

Anything else is a compilation error at the line of the rule (or of the mapper).

`tryAutoCast` and `allowNotNullAssertion` are arguments of `mapper` with the same meaning as in `MapConfiguration`:

```kotlin
val toDestinationObject = mapper<SourceObject, DestinationObject>(allowNotNullAssertion = true) {
    // ...
}
```

### Type conversions
When a source value does not fit the property and `tryAutoCast` is on, the compiler plugin converts it by itself.
The KSP plugins are not needed for that.

| Source | Destination | Conversion |
|---|---|---|
| Any type | A type with `to<Type>()` | `to<Type>()` of the source type or of the standard library, e.g. `toInt()`, `toString()` |
| Enum | Another enum | The constant with the same name |
| Collection | Another collection | Each element is converted by the rules of this table, then the collection is made: `ids.map { it.toString() }.toSet()` |
| Collection | `String` | `joinToString(", ")` |
| `String` | Collection | `split(", ")`, then as a collection |

A collection is any `Iterable`. The destination can be `List`, `MutableList`, `Set`, `MutableSet` or a type which they fit, such as `Collection`,
and any type with a `to<Type>()` extension of `kotlin.collections`, such as `HashSet` or `SortedSet`.

Two rules tune the conversions. They can follow `from Source::b` and each other:

| Rule | Meaning | Annotation |
|---|---|---|
| `Destination::a ifUnknown { ... }` | Computed when the constant of the source enum has no constant with the same name in the destination enum | `@KOMMEnum` |
| `Destination::a delimiter ";"` | The delimiter of a string which is joined of a collection or is split into one | `@KOMMIterableString` |

```kotlin
enum class SourceEnum { UP, DOWN, LEFT, RIGHT }

enum class DestinationEnum { UP, DOWN, OTHER }

data class SourceObject(
    val direction: SourceEnum,
    val previous: SourceEnum?,
    val ids: List<Int>,
    val tags: List<String>,
    val codes: String
)

data class DestinationObject(
    val direction: DestinationEnum,
    val previous: DestinationEnum,
    val ids: Set<String>,
    val tags: String,
    val codes: MutableList<Int>
)

val toDestinationObject = mapper<SourceObject, DestinationObject> {
    DestinationObject::direction ifUnknown { DestinationEnum.OTHER }
    DestinationObject::previous ifNull { DestinationEnum.UP } ifUnknown { DestinationEnum.OTHER }
    DestinationObject::codes delimiter ";"
}
```

The names of enum constants are compared during compilation. `LEFT` and `RIGHT` have no constants in `DestinationEnum`,
so the mapper above does not compile without `ifUnknown`. This is different from the enum plugin of KSP, which fails at run time.
Enums inside a collection have no `ifUnknown`: use `from { }` when their constants differ.

### Mapper composition
A mapper is a function, so a mapper can be made of other mappers. `use(...)` gives it the functions for the values which do not fit:

```kotlin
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
```
A value goes through the function which takes its type and returns the type of the property. The elements of a collection are converted in the same way:

| Property | Value |
|---|---|
| `address` | `toAddress(address)` |
| `billing` | `billing?.let { toAddress(it) }` |
| `lines` | `lines.map { toLine(it) }` |

* A function is any value of a function type: another mapper, a function reference such as `::toAddress`, or a lambda.
* It takes a value, or a value and the context: `(Value) -> Result`, `(Value, Context) -> Result` or `Context.(Value) -> Result`.
  The context of the mapper is given to it, so it has to be of the type which the function takes.
* A null value is not given to a function. It is handled as for any other conversion: with a nullable property, `ifNull` or `allowNotNullAssertion`.
* A function wins over the conversions of the table above, and it works when `tryAutoCast` is off.
* Two functions which convert the same types are a compilation error, and a function which converts nothing is a warning.
* A function is taken when the mapper is called, so a mapper can use a mapper which is declared after it, and itself:

```kotlin
data class Node(val name: String, val children: List<Node>)
data class NodeDto(val name: String, val children: List<NodeDto>)

val toNode: (Node) -> NodeDto = mapper {
    use(toNode)
}
```
`use` converts the properties of the source. To make a property of the whole source with another mapper, call it in `from`:

```kotlin
val toTransaction = mapper<Operation, Transaction> {
    Transaction::expense from { toExpense(it) }
}
```
`Transaction::expense from toExpense` is not possible: Kotlin can not tell a mapper from a lambda there.

### Exposed - ResultRow Mapping
The Exposed plugin of the compiler plugin maps a `ResultRow` of a table. Turn it on in the build script:

```kotlin
komm {
    exposed.set(true)
}
```
It adds the `komm-dsl-exposed` library to the main JVM source set and `komm-compiler-plugin-exposed` to the compiler plugin.

#### Classes declaration
```kotlin
object SourceObject: Table() {
    val id = integer("id").autoIncrement()
    val userName = varchar("name", 255)
    val age = integer("age").nullable()

    override val primaryKey = PrimaryKey(id)
}

data class DestinationObject(
    val id: Int,
    val name: String,
    val age: Int
)
```
#### Mapper declaration
```kotlin
val toDestinationObject = rowMapper<SourceObject, DestinationObject> {
    DestinationObject::name from SourceObject::userName
    DestinationObject::age ifNull { 18 }
}

val destinations = SourceObject.selectAll().map(toDestinationObject)
```
The result is a plain function: `(ResultRow) -> DestinationObject`, or `(ResultRow, Context) -> DestinationObject` for `rowMapper<SourceObject, DestinationObject, Context> { }`.

The columns of the table are the sources: a property gets `row[SourceObject.id]` of the same-named column.
All the rules and the type conversions above work the same way, and `it` of a lambda is the row:

```kotlin
DestinationObject::name from { "${it[SourceObject.firstName]} ${it[SourceObject.lastName]}" }
```
The table has to be an object.

### Plugins of the compiler plugin
The Exposed plugin is built on an interface which other plugins can implement: `KommSourcePlugin` of `komm-compiler-plugin`.
A plugin teaches the compiler plugin to map from a source which is not a class with properties:

* it comes with its own function to declare a mapper, as `rowMapper` is, which takes the rules as `RulesBuilder<P, S, D, C>.() -> Unit`,
  where `P` is the type whose properties are the sources and `S` is the value which the mapping function takes;
* `KommSourcePlugin.getSource` recognizes a call of that function and returns the properties of the source with the way to read each of them;
* the implementation is listed in `META-INF/services/com.ucasoft.komm.compiler.plugins.KommSourcePlugin` and its artifact
  is added to the class path of the compiler plugin:

```kotlin
dependencies {
    add("kotlinCompilerPluginClasspath", "com.example:my-komm-plugin:1.0.0")
}
```
A plugin works with the IR of the Kotlin compiler, so it is bound to the Kotlin version of the compiler plugin too.

### Limitations
* The rules have to be written in place, as a plain list: nothing inside `mapper { }` is executed.
* `to<Type>()` is looked for among the members of the source type and the extensions of `kotlin`, `kotlin.text` and `kotlin.collections`. Use `from { }` for anything else.
* The KSP plugins are not used by the compiler plugin. Enums and collections are converted without them, and Exposed has its own plugin; there is no equivalent of `@MapFunction` and of the `to` direction yet.
