# App layout and what a product adds

## Screens

The root shows one of these at a time, each replacing the one before:

| Part | When | Code |
|---|---|---|
| Splash | While the saved language and session are read | `presentation/root/App.kt` |
| Onboarding | The product supplies pages, this device has not seen them, and nobody is signed in | `presentation/screens/onboarding/` |
| Auth | Nobody is signed in; its own stack of screens: sign-in, and what it leads to | `presentation/screens/auth/` |
| Main | Somebody is signed in: the tabs | `presentation/screens/main/` |

The stack configurations are saved with the app's state, so they must never hold a password, a
code or a token.

Login leads to these, as `AppShell.auth` says (`AuthOptions`). A screen that is switched off has
no link and is not opened again from saved state.

| Screens | Option | Default |
|---|---|---|
| Forgot password, then a new password with the emailed code | `passwordReset` | on |
| Sign-up, then email verification with the emailed code | `register` | off |

Switch `register` on only where the backend's sign-up policy allows registration; it refuses every
registration until somebody sets that policy. `termsUrl` adds a link to the terms on the sign-up
screen. The backend has no route to send a verification code again, and it answers an unverified
address at sign-in like a wrong password, so Login offers "Enter a verification code" whenever
sign-up is on.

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
- Account shows the name and email of the cached profile, and signs out. A warning comes first
  while changes are unsent.

## Adding to the app

A product replaces the one `AppShell` definition from `productModule`
(`id/startapp/product/ProductModule.kt`). The skeleton leaves that module empty and loads it last,
and in Koin a later definition replaces an earlier one. Do not add the definition through
`initKoin { modules(...) }`: those modules load first and lose to the skeleton's.

`AppShell` holds the brand (name, logo, light and dark colours), the tabs, the intro pages and which
screens Login leads to.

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
