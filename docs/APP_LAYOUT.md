# App layout and what a product adds

## Screens

The root shows one of these at a time, each replacing the one before:

| Part | When | Code |
|---|---|---|
| Splash | While the saved language and session are read | `presentation/root/App.kt` |
| Onboarding | The product supplies pages, this device has not seen them, and nobody is signed in | `presentation/screens/onboarding/` |
| Auth | Nobody is signed in and sign-in comes first; its own stack of screens: sign-in, and what it leads to | `presentation/screens/auth/` |
| Main | Somebody is signed in, or guests are let in: the tabs, and full screens above them | `presentation/screens/main/` |

The stack configurations are saved with the app's state, so they must never hold a password, a
code or a token.

## Intro pages

The skeleton ships none. A product lists its own in `AppShell`:

```kotlin
AppShell(
    onboarding = listOf(
        OnboardingPage(title = "intro.welcome", body = "intro.welcome_body"),
        OnboardingPage(title = "intro.offline", body = "intro.offline_body", picture = { OfflinePicture() }),
    ),
)
```

`title` and `body` are keys of the words table or the text itself; `picture` is any composable and
may be left out. People swipe or press Next, and Back returns to the page before. Skip and the last
page's button both record the pages as seen on this device and open sign-in, or the tabs where guests
are let in.

## Sign-in screens

Login leads to these, as `AppShell.auth` says (`AuthOptions`). A screen that is switched off has
no link and is not opened again from saved state.

| Screens | Option | Default |
|---|---|---|
| Forgot password, then a new password with the emailed code | `passwordReset` | on |
| Sign-up, then email verification with the emailed code | `register` | off |

Switch `register` on only where the backend's sign-up policy allows registration; it refuses every
registration until somebody sets that policy. `termsUrl` adds a link to the terms on the sign-up
screen. Login then also offers "Enter a verification code".

Signing in to an account whose email is not verified opens the verification screen, also where
`register` is off. That screen can send a new code, once every two minutes. Both need a
backbone-sapiens newer than 0.21.1: older ones have no route to send a code again and answer an
unverified email like a wrong password.

An account with two-factor sign-in is asked for a code after the password. One that a policy will
not sign in without two-factor sets it up right there: the key to add to an authenticator app, a
code to confirm it, then the backup codes, and it is signed in once they are saved. This needs no
option.

## Tabs

Home, then the product's tabs, then the inbox if it is on, then Account. A product has room for two
tabs; a third stops the app at startup with a message. Home lists every registered resource the user may
read, so anything else is reached from there.

- Each tab keeps its screens, and an open record, while another shows and after the process is
  killed. The tabs stay on screen over a record opened in a tab; a full screen covers them.
- From 600dp width the bottom bar is a rail at the side.
- Back closes the top full screen, then what is open in the tab, then returns to Home, then leaves
  the app. That is the back button and gesture on Android and a swipe from the leading edge on iOS.
  A tab that shows a resource also has a back button on its list, which returns to Home.
- The back gesture drags the top screen of a stack away. A screen with back handling of its own, such
  as a record or a form, keeps that handling; inside a resource the gesture asks before it drops
  unsaved input. Changing tabs and closing a record opened from the Home list are not dragged.
- A banner shows while the device is offline.
- Account is a list: the profile, appearance, language, sync, the product's sections, about and
  signing out. A screen opened from it stays open like any other tab's.

### A product's own sign-in screen

`AppShell(signIn = ...)` replaces Login, both where sign-in comes first and over a guest's screen:

```kotlin
AppShell(
    signIn = { context, request ->
        object : ScreenContent {
            @Composable
            override fun Content() = ShopSignIn(context, request)
        }
    },
)
```

`SignInRequest` says why it is showing (`message`, `notice`, `email`), what a guest asked for and waits
(`pending`), how to leave without signing in (`onCancel`, null where there is nowhere to go) and how to
finish (`onSignedIn`). `links` opens the skeleton's forgot-password, sign-up and verification screens,
each null where Login would not offer it.

- Sign in through `LoginUseCase` or `AuthRepository` and only then call `onSignedIn`, on the main
  thread. They store the session and drop another person's local data. A sign-up that signs in does the
  same, and what waited runs once, as after Login.
- Everything Login does with an answer is now the screen's job, two-factor sign-in and an unverified
  email included.
- Keep view models in the context's instance keeper. What waits is saved with the app; anything typed
  is not, and a password must never be.
- The screen is built again after one of the linked screens finishes, so read `notice` and `email`.

## Account

| Part | What it does |
|---|---|
| Profile | Name, email and the product's rows. Read only. Without a profile from the service it says so |
| Appearance | Follow the device, light or dark; saved on the device. Not shown for a light-only brand |
| Language | Follow the device, English or Indonesian; saved on the device |
| Security | Change password, two-factor sign-in where the product names its routes, and sign out everywhere |
| Sync | Changes waiting, failed and in conflict, the last sync without errors, Sync now and Try again |
| About | The brand's name, the app's version and the product's links |
| Sign out | Ends this device's session only. It asks first; while changes are unsent the question is a warning about them |

### Signing out

"Sign out" sends the refresh token with `"scope": "session"` and clears this device whether or not
the server can be reached, as it always did. "Sign out everywhere" asks first, then gives the same
warning about unsent changes. It refreshes the session and sends `"scope": "all"`: the backend
answers success to a token it does not know and ends nothing, and a token it has just issued is one
it knows. Unless the server confirms, the person stays signed in and is told so. If the session had
already ended, this device is cleared and the person is told that others may still be signed in.

A backend that does not know `scope` yet ignores it, so there both of them end every session of the
account.

### Password

Change password sends the current and new password with the stored refresh token. The server keeps
this session, ends the account's others (their access tokens work until they expire) and issues no
new tokens. A 401 from this route does not sign the person out.

### Two-factor sign-in

Off unless the product says where its service mounts the identity module's self-service routes
(`/mfa`, `/mfa/enrolment`, `/mfa/enrolment/confirm`, `/mfa/backup-codes/regenerate`,
`/mfa/disable`), behind authentication:

```kotlin
AppShell(account = AccountContent(twoFactorPath = "api/v1/me")) // answers at /api/v1/me/mfa
```

The path is below the service's address. Account then shows whether it is on, and turns it on or
off and renews the backup codes. The server asks for no password to turn it on; turning it off takes
a code or a backup code, and new codes take a code.

The setup key, codes and passwords are held in memory only, never in saved navigation state, and
requests with `mfa` in their path are left out of the HTTP log. Copying the key or the backup codes
takes a tap; Android is told that the copy is sensitive, iOS offers no such mark here. There is no
QR code: the key is copied, or the `otpauth://` link opens an authenticator app.

## Adding to the app

A product replaces the one `AppShell` definition from `productModule`
(`id/startapp/product/ProductModule.kt`). The skeleton leaves that module empty and loads it last,
and in Koin a later definition replaces an earlier one. Do not add the definition through
`initKoin { modules(...) }`: those modules load first and lose to the skeleton's.

`AppShell` holds the brand (see [Look](#look)), the tabs, the intro pages, the
inbox switch, which screens Login leads to and what Account shows of the product's.

## Look

`AppShell(brand = Brand(...))` sets how the app looks, on the skeleton's own screens too. Whatever is
left out keeps the skeleton's look.

| `Brand` | Changes | Default |
|---|---|---|
| `lightColors`, `darkColors` | The colour schemes | The skeleton's |
| `lightOnly` | Keeps the app light and takes the appearance choice off Account | off |
| `typography` | All text styles. Composable, so it can use fonts from Compose resources | The system font |
| `shapes` | `medium` rounds text fields, `extraLarge` sheets and dialogs, `small` outlined buttons | Material's |
| `buttonShape` | The shape of the filled and outlined buttons | Pill, `shapes.small` when outlined |
| `lightAction`, `darkAction` | Container and content colour of the filled main buttons, apart from `primary`, which links and focused fields keep | `primary` |

`lightAction` and `darkAction` reach `PrimaryButton`, the onboarding button and the buttons of the
empty and error states. The printer, tree and discount code widgets keep colours of their own. A
product chooses colours that read on each other.

```kotlin
AppShell(
    brand = Brand(
        name = "Sample",
        lightOnly = true,
        lightColors = sampleColors, // primary stays for links and focus
        typography = { sampleTypography() },
        buttonShape = RoundedCornerShape(12.dp),
        lightAction = ActionColors(container = accent, content = Color.White),
    ),
)
```

### Tab bar and rail

`Brand(navigation = { NavigationStyle(...) })` styles both. It is read inside the theme, so it can take
colours from `MaterialTheme.colorScheme`. The skeleton still draws the items: their semantics, badges,
insets and touch size do not change, and the selected tab is announced whatever marks it.

| `NavigationStyle` | Changes | Default |
|---|---|---|
| `mark` | `TabMark.Pill`, `Line` (along the top of the bar, the leading edge of the rail) or `None` | `Pill` |
| `markColor` | The pill's or line's colour | Material's; `primary` for a line |
| `selectedColor`, `unselectedColor` | Icon and label | Material's |
| `label`, `selectedLabel` | The labels' text style, without a colour | Material's |
| `borderColor` | A hairline between the bar or rail and the screen | none |
| `railHeader` | Drawn above the rail's tabs, such as a logo | none |

Icons are `AppTab(icon, selectedIcon)` for a product's tabs and `Brand(homeIcon, inboxIcon,
accountIcon)` for the others, each a `TabIcons(icon, selected)`.

```kotlin
Brand(
    homeIcon = TabIcons(Icons.Outlined.Home),
    accountIcon = TabIcons(Icons.Outlined.Person),
    navigation = {
        val label = MaterialTheme.typography.labelMedium
        NavigationStyle(
            mark = TabMark.Line,
            markColor = accent,
            selectedColor = MaterialTheme.colorScheme.onSurface,
            unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant,
            label = label,
            selectedLabel = label.copy(fontWeight = FontWeight.SemiBold),
            borderColor = MaterialTheme.colorScheme.outlineVariant,
            railHeader = { SampleLogo() },
        )
    },
)
```

### App name and launcher icon

`Brand(name)` is the name inside the app. The name and icon on the device belong to each platform,
and so does the scheme of the addresses that open the app (`mobileapp://...` here). A product sets both in two
files this skeleton does not have, and replaces the icon in its clone:

| | Android | iOS |
|---|---|---|
| Name, scheme | `APP_NAME` and `APP_URL_SCHEME` in `product.properties`, in the root | The same two in `ios/Configuration/Product.xcconfig` |
| Store id | `APP_ID` in `product.properties` | `APP_ID` in `ios/Configuration/Product.xcconfig` |
| Version | `APP_VERSION_CODE` and `APP_VERSION_NAME` in `product.properties` | The version of the Xcode target |
| Icon | `ic_launcher*` in `android/src/main/res/mipmap-*` | `ios/iosApp/Assets.xcassets/AppIcon.appiconset` |

## Home tab

Home lists the registered resources. `AppShell(home = opener)` puts the product's own screens there
instead; the opener gets the id `home`, and its `onClose` does nothing.

## Badges

`AppTab(badge = flow)` shows the flow's number on the tab while it is above zero. A number about
somebody's data has to return to zero when their session ends; the skeleton cannot know what a
product counts, so the product does it in `onSessionEnded`.

## Ending a session from the product

A product that ends the session itself, for instance after deleting the account, clears what the auth
repository holds and emits `AppEvent.SessionClosed(notice)`. The tabs become a guest's as when a session
expires, and the person reads the words of `notice` instead of "session.expired".

## Full screens

A full screen covers the tabs and the bar or rail, for what should own the window: one record with its
own action bar, a payment, a wizard. A product names them, and any screen opens one:

```kotlin
AppShell(covers = mapOf("detail" to detailOpener))

navigator.cover("detail", id) // from inside any screen
```

Every `ScreenOpener` gets the `AppNavigator`: `cover`, `closeCover`, `selectTab` (by a product tab's
id or one of `TabIds`) and the session gate below. A full screen's `onClose` closes that screen. Full
screens stack, one that is open already comes to the top instead of opening twice, and they are saved
with the app's state by name and id, so the id must hold nothing secret.

## Guests

```kotlin
AppShell(
    access = Access.Guest,
    onPendingAction = { pending, navigator -> if (pending.name == "save") save(pending.args.getValue("id")) },
)
```

The default, `Access.SignInFirst`, shows nothing before sign-in. With `Access.Guest`:

- The tabs show with or without a session. A guest has no permissions, so whatever asks for one is
  hidden, and so is the inbox. Account offers sign-in in place of the profile, security, sync and
  signing out, and of the product's settings only those with `showToGuest`.
- A screen asks for a session through its navigator. `navigator.withSession(PendingAction("save",
  mapOf("id" to id)))` hands the request to `onPendingAction` at once when somebody is signed in.
  Otherwise sign-in opens over the current screen, and the request runs once after signing in.
  Closing sign-in drops it. `navigator.signIn()` only signs in, and `navigator.isSignedIn` says
  whether there is a session.
- The request is saved with the app's state, so it survives the process being killed while the person
  types a password. Put ids and choices in it, never a password or a token.
- A session that ends, by expiry or by signing out, leaves the person on the same tab and full screens
  and removes what signing out removes. The screens are built again, so records open inside a tab and
  typed input are gone. A tab the guest may not see gives way to Home. After an expiry the app says so
  once.
- Sync is asked for only while there is a session, and the periodic background sync does nothing
  without one.
- `AppShell(onSessionEnded = { badges.clear() })` is where a product forgets what it holds about the
  person in memory, in a singleton for instance. It runs on sign-out and when a session expires, in
  both access modes, before the screens are built again and before anybody else can sign in. It also
  runs at a start that finds the session ended while the app was closed.
- Data a guest keeps in the local database does not survive signing in: the first sign-in clears the
  database, as it does for any user other than the one whose data it holds. A screen open to guests
  has to watch `isSignedIn` for what it shows about the person.

iOS does not restore saved state yet, so there a killed process starts afresh.

## Notification inbox

Off unless the product switches it on with `AppShell(inbox = true)`. It adds a tab between the
product's tabs and Account, with a badge for what is unread. It lists the signed-in person's in-app
notifications newest first, marks one read when it is opened, and marks all read.

- The routes are those of the identity module's inbox: `GET /notifications/me`,
  `GET /notifications/me/unread-count`, `POST /notifications/me/read-all` and
  `POST /notifications/:id/read`, under `/api/v1` by default. The service chooses where they are
  mounted; for another place, replace the Koin definition from `productModule`:

  ```kotlin
  single<NotificationInbox> {
      NotificationInboxApiClient(get(named("authenticated")), "${ApiConfig.baseUrl}/identity")
  }
  ```

- The badge is read when the app starts, when it comes back to the front, when the inbox is selected
  and after marking. There is no timer and no push.
- A notification shows its title, message and time. Its link and action are not offered: the app has
  no screen a server's address could open.
- The text is personal. It is kept in memory only, and notification requests are left out of the
  HTTP log. Any other request whose path contains `/notifications/` is left out too.
- A service without these routes gets a message saying it has no inbox.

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

`AccountContent` adds rows about the user, sections that open screens of the product's, links
under About, and where two-factor sign-in is. It can also leave out the appearance or language choice; what was saved before still
applies. `showSignOutEverywhere = false` and `showSync = false` leave out those two; both show unless a
product says otherwise.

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

### A product's own Account content

`AccountContent(screen = ...)` replaces the tab's list with the product's screen, an `AccountOpener`.
It gets `AccountActions`:

| | |
|---|---|
| `navigator`, `user` | `user` is null for a guest, and while or when the profile cannot be read; `navigator.isSignedIn` tells which |
| `signOut()`, `signOutState` | The skeleton's sign-out with its questions; the state has `isSigningOut` and `signOutProblem` |
| `openChangePassword()`, `open(itemId)` | Opens change password, or one of `settings`, on top of the content; Back returns to it |
| `language`, `chooseLanguage()` | The app's language |

The content draws its own top bar and rows, so `profileRows`, `aboutLinks` and the `show...` switches do
not apply to it. Two-factor sign-in, sign out everywhere, appearance and sync are only on the skeleton's
list for now. `user` is read once per session: a screen that edits the profile shows the new values from
its own data.

## Building blocks for screens

### Window width

`currentWindowWidthClass()` is `Compact` below 600dp, `Medium` below 840dp and `Expanded` from
there. `WindowWidthClass.of(width)` does the same for a width measured in a layout. It is the
window's width, not the device's kind, so split screens follow too.

### Adaptive sheet

`AdaptiveSheet(title, onDismiss, wideStyle, actions) { content }` is a bottom sheet on a compact
window. On a wider one it is a dialog, or with `AdaptiveSheetStyle.Side` a sheet along the end edge.
It has a close button, content that scrolls (so no lazy list inside) and an optional row of actions
that stays at the bottom. It is open for as long as it is composed. Keep what the person typed
outside it: a change of form drops what the content only remembers.

### Remote pictures

`RemoteImage(url, contentDescription, modifier, contentScale, colorFilter)` loads a picture over http or https
with Coil, decodes it at about the size it is drawn and caches it in memory and on disk. Give it a
size or an aspect ratio; it has none of its own. `colorFilter` recolours the picture, not the
placeholder or the unavailable icon.

- **No session.** Pictures are fetched by a client of their own that has no access token, because
  an address can point anywhere. A private picture needs an address that carries its own
  permission, such as a signed one.
- **Signing out deletes every cached picture**, with the offline data, also when another user signs
  in. An expired session keeps them, as it keeps the offline data.
- **Cached by address.** The server's cache headers are ignored, so a changed picture needs a new
  address.

### Web pages over the app

`rememberInAppBrowser()` opens a web page in the system's own browser tab over the app (Custom Tabs,
`SFSafariViewController`), for pages the app must not read, such as a payment. `open(url)` is false when nothing can
show the address.

- **Coming back.** The page ends by opening `<APP_URL_SCHEME>://return`, from a button or, on Android, by itself. iOS
  asks the person before a page opens an app without a tap.
- **The address proves nothing.** Any page or app can open it, so it carries no result. Ask the server when the screen
  is in front again.
- **While the tab is open** the app is still active on iOS and can `close()` the tab itself, for example when the
  server says the payment arrived. Do that from the component's scope, not from a `LaunchedEffect`: iOS does not redraw
  a screen the tab covers. On Android the app's screen is stopped until the tab is gone.
