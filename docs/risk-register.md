# Risk register

Changes to auth, permissions, data erasure or a shared contract, each with the check that proves it.
The weekly full run checks the open lines first and clears them.

| Date | What changed | Proven by |
|---|---|---|
| 2026-12-24 | Sign-in follows the backend's public auth routes (JSON bodies, two-factor answer, logout revokes the session). The access token's real lifetime is stored, a refused token is refreshed, and only a 400 or 401 from the refresh endpoint ends the session. Debug logs hold no tokens or passwords. | `AuthApiClientTest`, `AuthenticatedHttpClientTest`, `SecureTokenStorageTest`, `AuthRepositoryImplTest`. iOS Keychain store, overwrite, read after relaunch and delete were checked in the app on a simulator. Open: not checked on a device, and no walk against a running backend was done. |
| 2026-12-24 | Sign-in screens with the two-factor second step. The device remembers whose data it holds (the token's `sub` claim): a sign-in by another user, or by one that cannot be named, deletes the offline data and the cached profile before the token is stored, and signs nobody in if that fails. The local `todo` and `media_cache` tables are not part of that deletion. | `SignInDataOwnershipTest`, `LoginViewModelTest`, `RootComponentTest`, `HomeViewModelTest`, `AuthApiClientTest`. Open: no walk on a device or against a running backend. |
| 2026-12-24 | CRUD screens show create, edit and delete only with the matching permission (the server still decides). The repository contract gains reads that skip the cache, used by pull to refresh and the edit form. | `ResourceComponentTest`, `ResourceListDetailTest`, `BaseCrudFormViewModelTest`, `OfflineFirstRepositoryCrudTest`. Open: no walk on a device or against a running backend. |
