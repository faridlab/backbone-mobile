# App layout and what a product adds

## Screens

The root shows one of these at a time, each replacing the one before:

| Part | When | Code |
|---|---|---|
| Splash | While the saved language and session are read | `presentation/root/App.kt` |
| Onboarding | The product supplies pages, this device has not seen them, and nobody is signed in | `presentation/screens/onboarding/` |
| Auth | Nobody is signed in; its own stack of screens, sign-in only so far | `presentation/screens/auth/` |
| Main | Somebody is signed in: the tabs | `presentation/screens/main/` |

The stack configurations are saved with the app's state, so they must never hold a password, a
code or a token.

There is no onboarding screen yet: `OnboardingScreen` passes the pages over without recording them
as seen.

## Tabs

Home, then the product's tabs, then Account. At most four fit, so a product has room for two; a
third stops the app at startup with a message. Home lists every registered resource the user may
read, so anything else is reached from there.

- Each tab keeps its screens, and an open record, while another shows and after the process is
  killed. The tabs stay on screen over an open record.
- From 600dp width the bottom bar is a rail at the side.
- Android back closes what is open in the tab, then returns to Home, then leaves the app. iOS has
  the back buttons of the top bars only. A tab that shows a resource has such a button on its list,
  which returns to Home.
- A banner shows while the device is offline.
- Account is a list: the profile, appearance, language, sync, the product's sections, about and
  signing out. A screen opened from it stays open like any other tab's.

## Account

| Part | What it does |
|---|---|
| Profile | Name, email and the product's rows. Read only. Without a profile from the service it says so |
| Appearance | Follow the device, light or dark; saved on the device |
| Language | Follow the device, English or Indonesian; saved on the device |
| Sync | Changes waiting, failed and in conflict, the last sync without errors, Sync now and Try again |
| About | The brand's name, the app's version and the product's links |
| Sign out | A warning comes first while changes are unsent |

## Adding to the app

A product replaces the one `AppShell` definition from `productModule`
(`id/startapp/product/ProductModule.kt`). The skeleton leaves that module empty and loads it last,
and in Koin a later definition replaces an earlier one. Do not add the definition through
`initKoin { modules(...) }`: those modules load first and lose to the skeleton's.

`AppShell` holds the brand (name, logo, light and dark colours), the tabs, the intro pages and
what Account shows of the product's.

This gives a registered resource called `bucket` a tab of its own:

```kotlin
internal val productModule = module {
    single {
        get<Words>().add(Language.English, mapOf("bucket.title" to "Buckets"))
        get<Words>().add(Language.Indonesian, mapOf("bucket.title" to "Wadah"))
        AppShell(
            brand = Brand(name = "Sample"),
            tabs = listOf(
                AppTab(
                    id = "bucket", // the resource's name, which the opener looks up
                    label = "bucket.title",
                    icon = Icons.Default.Folder,
                    screen = checkNotNull(get<HomeResources>().opener),
                    permission = "bucket.bucket:read",
                ),
            ),
        )
    }
}
```

The resource has to be registered before the first screen is shown, as
[CRUD_SCREENS.md](CRUD_SCREENS.md) describes.

For a screen that is not a resource, give `screen` a `ScreenOpener` that builds a component on the
context it receives and returns its `ScreenContent`. A tab with a `permission` is hidden from a
user without it; this only hides it, and the server still decides.

### Account

`AccountContent` adds rows about the user, sections that open screens of the product's, and links
under About. It can also leave out the appearance or language choice; what was saved before still
applies.

```kotlin
AppShell(
    account = AccountContent(
        profileRows = { user -> listOf(ProfileRow("profile.username", user.username)) },
        settings = listOf(
            SettingsSection(
                title = "support.title",
                items = listOf(SettingsItem(id = "help", label = "help.title", screen = helpScreen)),
            ),
        ),
        aboutLinks = listOf(AboutLink(label = "about.terms", url = "https://example.com/terms")),
    ),
)
```

A settings item's `screen` is a `ScreenOpener`, as a tab's is; its `onClose` returns to Account. Its
id is kept in the saved navigation state. An item with a `permission` is hidden from a user without
it, and a section with no item left is not shown. The labels are words, added as for a tab.
