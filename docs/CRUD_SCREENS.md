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

## Saving again after a timeout

After a timeout nobody knows whether the server stored the record. A create therefore carries an
`Idempotency-Key`, and saving the same input again sends the same key, also after the process was
killed. **This prevents a duplicate only if the backend honours the key.** A backend without
support ignores it and stores a second record. Changing the input first makes it a new create with
a new key, so then both records can exist.

## Show the screens

Home lists every registered resource the user may read and opens its screens, so there is nothing
more to write. To open them from another place:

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
