# List, detail and form screens

One set of screens serves every kind of record. An app describes a record once, as a `Resource`,
and registers it; nothing is written per screen and no generated file is edited.
`presentation/resource/TodoResource.kt` is a complete example that works without a backend.

## Register a generated entity

The generator gives the entity, its form data, its service and its API client. It gives no
repository and no way from a record back to form data, so those two are written here. The example
is `Bucket`; put it in a hand-written file of your own.

```kotlin
val bucketModule = module {
    single { BucketApiClient(get(named("authenticated")), BuildConfig.API_BASE_URL) }
}

fun ResourceRegistry.registerBuckets(api: BucketApiClient, cacheDao: CacheDao, connectivity: ConnectivityMonitor) {
    val repository = api.toRepository("bucket", cacheDao, connectivity)
    register(
        Resource(
            name = "bucket",
            title = "Buckets",
            service = BucketService(repository.toUseCases()),
            id = { it.id },
            line = { ListLine(it.name, it.slug, it.status.displayName) },
            rows = { listOf(DetailRow("Name", it.name), DetailRow("Type", it.bucketType.displayName)) },
            form = bucketForm,
            permission = "bucket.bucket",
            searchFilter = "name[contain]",
        ),
    )
}

private val bucketForm = ResourceForm<Bucket, BucketFormData>(
    fields = listOf(
        textField("name", "Name", { it.name }, { f, v -> f.copy(name = v.orEmpty()) }, required = true),
        choiceField(
            "bucketType", "Type", listOf(BucketType.User, BucketType.System),
            { it.bucketType }, { f, v -> f.copy(bucketType = v) }, required = true,
        ) { it.displayName },
        intField("autoDeleteAfterDays", "Delete after days", { it.autoDeleteAfterDays },
            { f, v -> f.copy(autoDeleteAfterDays = v) }),
        switchField("enableCdn", "CDN", { it.enableCdn }, { f, v -> f.copy(enableCdn = v) }),
        // ... one line per field a person edits
    ),
    blank = { BucketFormData() },
    of = { bucket -> BucketFormData(name = bucket.name, /* every other property */) },
)
```

Call it once at startup, before the first screen is shown, the same way a sync handler is
registered:

```kotlin
val koin = KoinPlatform.getKoin()
koin.get<ResourceRegistry>().registerBuckets(koin.get(), koin.get(), koin.get())
```

## Rules

- **`of` must copy every property of the form data.** Saving replaces the record, so a property
  left at its default is cleared on the server, whether or not the form shows it.
- **A field's key is the property name**, so that validator and server errors land on it. Case and
  underscores are ignored (`due_date` matches `dueDate`). Errors that match no field show above the
  Save button.
- A field the form data requires (a `required("status")` in the generated mapper) needs an input,
  or a value set in `blank`.
- `form = null` makes a resource read and delete only.
- `searchFilter = null` hides the search box.
- Create, edit and delete show only with `<permission>:create`, `:update` and `:delete`;
  `permission` defaults to the resource's `name`. These checks only hide buttons: the server
  decides what a user may do.

## Words and languages

The text of the intro, sign-in, Home, inbox, Account, list, detail and form screens comes from one table in
`presentation/words/`, in English (`EnglishWords.kt`) and Indonesian (`IndonesianWords.kt`). The
language is the person's saved choice, else the device's, else English.

A product adds words, or replaces built-in ones, from its own code. Do it at startup, before the
first screen is shown:

```kotlin
val words = KoinPlatform.getKoin().get<Words>()
words.add(Language.English, mapOf("bucket.title" to "Buckets", "home.title" to "Start"))
words.add(Language.Indonesian, mapOf("bucket.title" to "Wadah", "home.title" to "Mulai"))
```

- A resource's `title`, field and row labels, option labels and a line's `status` may each be a
  key or the text itself: text that is no key is shown as it is. A row's `value` is the record's own
  data and is only looked up with `DetailRow(..., isWord = true)`.
- A word missing in Indonesian shows in English. A key missing in both shows as the key.
- In a composable, `LocalWords.current("key")`; `{name}` placeholders are filled from `args`, and
  `count` picks `key.one` or `key.other`.
- A view model keeps a key, or a `Phrase` when there are placeholders, never translated text, so
  that open screens follow a change of language. A server's message is kept and shown as sent.
- `words.choose(Language.Indonesian)` changes the language at once and saves it; `choose(null)`
  follows the device again. `words.choice` holds the saved choice. No screen offers this yet.
- A skeleton word goes into both built-in files; `WordsTest` fails when their keys or
  placeholders differ.

Still in English: the text fields under `components/input/textfields/` other than the date field,
components no built-in screen uses, and the checks generated validators run on the device. The
calendar inside the date picker follows the device's language, not the chosen one.

## Saving again after a timeout

After a timeout nobody knows whether the server stored the record. A create therefore carries an
`Idempotency-Key`, and saving the same input again sends the same key, also after the process was
killed. **This prevents a duplicate only if the backend honours the key.** A backend without
support ignores it and stores a second record. Changing the input first makes it a new create with
a new key, so then both records can exist.

## Show the screens

Home lists every registered resource the user may read and opens its screens, so there is nothing
more to write. A resource can also have a tab of its own ([APP_LAYOUT.md](APP_LAYOUT.md)). To open them from another place:

```kotlin
val component = ResourceComponent(componentContext, registry.find("bucket")!!, can, onClose = { /* leave */ })
// in Compose
ResourceContent(component)
```

Give each component its own child context. The root context must keep instances and saved state
(`defaultComponentContext()` on Android), so that unsaved input survives rotation and the process
being killed.

## A repository of your own

A repository that implements `CrudRepository` directly and caches must also override
`findFreshById` and `findAllFresh`: pull to refresh and the edit form use them to get past the
cache. `OfflineFirstRepository` and `toRepository` already do.

Pass the `idempotencyKey` that `create` receives on to the API client. A subclass of
`OfflineFirstRepository` gets it in `createInApi`.
