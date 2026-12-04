# Session Handover: Vibe-Code Audit & Remediation (`Nhóm 1 + Nhóm 2 + Nhóm 3`)

## 1. Context & Diff Overview
- **Branch:** `feat/bluetooth-scale` (with pre-existing `MERGE_HEAD` intact; `gradle/libs.versions.toml` conflict resolved to `okhttp = "5.5.1"`, single Material 3 via Compose BOM).
- **Nhóm 1 (Build, Supply Chain & Security):**
  - Pinned CI actions to commit SHAs, added `distributionSha256Sum` in `gradle/wrapper/gradle-wrapper.properties`, removed Base64 secrets/`ApiKeyObfuscator.kt` from `BuildConfig`, configured external `RELEASE_STORE_*` signing, moved `firebase-appcheck-debug` to `debugImplementation`, and enabled `lint { abortOnError = true; checkReleaseBuilds = true; baseline = file("lint-baseline.xml") }`.
  - Authored `firestore.rules` + `storage.rules`, migrated `AiChatRepository` & `FeedbackRepository` to backend proxy + Firebase ID Token, fixed `HttpClient` redirect header stripping, removed `SupabaseClient.upsert(serviceRoleKey)`, made `FirestoreRepository` fail-closed on null UID, scoped `StorageBackupManager` under `backups/$uid/`, fixed `assetlinks.json` (`com.giathinh.canlua`) and `AndroidManifest.xml` (dropped `http`), and hardened `gas/*.js` + `tools/telegram_webhook.js`.
- **Nhóm 2 (Data, Sync & Settlement):**
  - Bumped `AppDatabase` `version = 21` (`21.json` exported via KSP) with `MIGRATION_20_21` adding `index_cards_ownerUid_date` & `index_cards_ownerUid_riceVariety`, deduplicating `syncId`, backfilling `card_sync_state`, and dropping `weather_cache`; hardened `MIGRATION_19_20` against empty/duplicate `firestoreId`s.
  - Added `overpaidAmount` & `revision` parity across `FirestoreCard`, `SyncManager`, and `firestore.rules` (via `firestore-rules-author`); eliminated sync ping-pong via `recalculatePulledCard` and `PullDedupResolver.Action.LinkOnly`; added `syncMutex: Mutex` + `SyncSessionCoordinator.isValid(session)` guards + owner-scoped pending child counts; converted `CardRepository` Flows to `observeUid().flatMapLatest`; wired `MutationReceipt` idempotency into `editCardFinancials`; marked `CardSyncState.STATE_DELETED` on delete; escaped control characters via `JSONObject.quote`; guarded anonymous orphan claiming.
  - Standardized `RiceSettlement` calculations on `BigDecimal` (`RoundingMode.HALF_UP`) and updated `WeightSummaryCard` to use `RiceCalculator.calcTotalImpurity(...)`.
- **Nhóm 3 (UI P0, Bluetooth Scale, Crypto/Monetization & i18n/Compose Polish via `/swarm`):**
  - **`ui-nav-locale`:** Switched `MainActivity` to `AppCompatActivity` + `Theme.AppCompat.DayNight.NoActionBar` + `AppLocalesMetadataHolderService`, moved `LocaleUtil.applyLanguage` into `LaunchedEffect(language)` with equality guard, preserved cold/warm-start `/share/{cardId}` deeplinks via `pendingDeeplinkCardId` + `onNewIntent`, fixed infinite Pull-to-Refresh & `deleteCard` `viewModelScope` race, switched `MainScreen` connectivity to `produceState`, stabilized farmer/trader role route switching & `SettingsScreen` save-before-restart.
  - **`bt-scale`:** Set `activeSocket` before `connect()`, moved `disconnect()` close to `Dispatchers.IO`, discarded buffer-overflow frames cleanly, fixed header/channel prefix parsing (`CH1:`, `ID 2`), required `MIN_STABLE_FRAMES = 3` for explicit `ST` stability + `markManualCapture()` across `SEMI_AUTO` -> `AUTO_CAPTURE`, and emitted `_scaleCaptureEvents` only after Room write succeeds.
  - **`crypto-monetize`:** Upgraded `CccdCrypto` to `v3:` `AES/GCM/NoPadding` (210k `PBKDF2WithHmacSHA256`, `kotlin.io.encoding.Base64` for API 24+, fail-closed, backward-compatible `v2:`/`v1`), encrypted `Card.toFirestoreCard().cccd` end-to-end, updated `ProfileRepository` UID-bound crypto + fallback, blocked clock-rollback grace in `PremiumState` & removed mock Premium self-grant in `PremiumScreen`, enforced `http`/`https` in `CustomTabsLauncher`, and wrapped `RicePriceDao.replaceAll` in `@Transaction`.
  - **`i18n-compose`:** Added all 6 missing keys across `values-en`, `values-km`, `values-lo`, and `values-zh-rCN` `strings.xml`; enforced `Locale.US` numeric formatting in `WeightInputScreen`; keyed drafts in `WeighOptionsSheet`; cached `NativeAdCard` drawables & guarded `setNativeAd` by instance; raised interactive targets in `CardItem`/`ProfileComponents` to `48.dp`; sanitized `AuthViewModel` error messages & switched to atomic `_uiState.update`.

## 2. Results & Test/Detekt Status
- Final verification gate executed by `verifier-g3` after all fixes:
  `.\gradlew.bat :app:detekt :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:compileDebugAndroidTestKotlin --rerun-tasks --console=plain`
  -> **PASSED** (`exit code 0`, `BUILD SUCCESSFUL in 5m 7s`, 74 actionable tasks):
  - `:app:detekt`: **PASSED** (0 issues)
  - `:app:testDebugUnitTest`: **PASSED** (`SUITES=35 TESTS_TOTAL=323 FAIL=0 ERR=0 SKIP=0`)
  - `:app:lintDebug`: **PASSED** (0 errors; 4 warnings noted: 1 `PluralsCandidate` in `values-en/strings.xml`, 3 `UnusedResources` in `values/strings.xml` `premium_success_*`)
  - `:app:assembleDebug`: **PASSED**
  - `:app:compileDebugAndroidTestKotlin`: **PASSED**
- Earlier verified: `firebase deploy --only firestore:rules --dry-run --non-interactive` exited `0`; Room schema `21.json` generated and verified.
- **Not run in this environment:** Connected Android device/emulator execution of `androidTest` (including `Migration19To20Test`) and real Play Billing / Bluetooth indicator hardware tests.

## 3. Lessons Learned
- `java.util.Base64` is API 26+, whereas `minSdk = 24`; Lint `NewApi` caught it immediately once `abortOnError = true` was enabled after refactoring. `kotlin.io.encoding.Base64` works uniformly on API 24+ and JVM unit tests.
- On branches with uncommitted edits and active `MERGE_HEAD`, swarm authors must use `workspace = "inherit"` with strict zero-overlap file ownership and a single sequential Gradle gate runner (`verifier-g3`).

## 4. Technical Debt / `shortcut:` ledger
- Existing baseline debts tracked in `app/lint-baseline.xml` (49 baseline errors / 222 warnings) and `config/detekt/baseline.xml` remain queued for incremental cleanup.
- Play Billing v7+ integration for `PremiumScreen` / server receipt verification still needs end-to-end backend + Play Console setup (mock self-grant removed; checkout shows billing-unavailable message until wired).
- Key rotation for previously exposed third-party credentials (`OPENROUTER_API_KEY`, `TELEGRAM_BOT_TOKEN`, `SUPABASE_GAS_KEY`, service account history) must be completed operationally outside the repo.
- Pre-existing unused strings `premium_success_*` in `values/strings.xml` and `PluralsCandidate` in `values-en/strings.xml` triggered minor Lint warnings.

## 5. Next Steps
1. Run `./gradlew :app:connectedDebugAndroidTest` on an Android emulator/device (especially API ≤ 32 and API 33+ for locale & `Migration19To20Test` + v20→v21 live check).
2. Wire backend proxy deployment (`BACKEND_PROXY_URL`) + Play Billing backend verification, and rotate exposed keys/service-account credentials.
3. Resolve merge commit state (`git status`) carefully when ready to commit/PR.
