# Session Handover: M0–M3 UX, Motion, Hiệu năng & Ads (`2026-12-06`)

## 1. Context & Diff Overview
- **Nhánh:** `feature/ux-motion-ads-upgrade` (working tree chưa commit, `git diff --cached` trống).
- **Phạm vi thay đổi:** `41` file tracked được sửa và `9` file mới (`AdEffectiveConfig.kt`, `AdExposureStore.kt`, `AdTelemetryLogger.kt`, `RewardLedgerStore.kt`, `AdConfigAndRewardLedgerTest.kt`, `AdConsentManagerInitTest.kt`, `docs/audits/2026-12-06_m0-ux-motion-ads-audit.md`, `docs/ux-motion-ads-upgrade.md`, và tài liệu bàn giao này).
- **M0:** Khảo sát codebase, thiết lập Event Dictionary `canlua_*`, khôi phục cache Gradle 9.5.1, ghi nhận baseline.
- **M1:** Sửa báo thành công giả, chống double-submit và giữ input khi lỗi DB ở `CardListViewModel` / `CreateCardDialog` / `MainScreen`, `CardDetailViewModel` / `CardDetailScreen` (kèm `restoreWeightEntry` + `UndoWindowTracker`), và `MarketScreen`; thêm `rememberDelayedLoading` (`170ms`), đồng bộ `view_native_ad*.xml` (`48dp`, AdChoices padding, localized contentDescription) và 8 key mới trên 5 locale (`1033` strings).
- **M2:** Gỡ `RequestLowRefreshRate()` và `delay(350L)` chặn dữ liệu ở `WeightInputScreen`, đồng bộ `NavTransitions` (`180/120/210ms`) và `MainActivity` (`220/160ms` + `reportFullyDrawn()`), đổi sang `navigateSingleTop`, nâng cấp `PerformanceTracker` tính `p50/p95/p99` và jank theo `1000/Hz`.
- **M3:** Triển khai `AdEffectiveConfig` + parser/fallback + kill switch qua `FirebaseRemoteConfigManager`, `AdExposureStore` (chặn phiên đầu, ≥ 3 tác vụ phân biệt, cooldown ≥ 180s/240s từ `dismiss`/đầu phiên, ≤ 2/phiên, ≤ 4/24h, boundary 30p background, external click trip, guard lùi đồng hồ/reboot), `InterstitialAdManager` & `NativeAdLoaderManager` (khóa fullscreen toàn cục, expiry 60m, `onAdShowedFullScreenContent`, `onAdPaid` dedup), `RewardLedgerStore` idempotent, Native ≥ 8 mục (`index 7`), và tắt welcome slot ở `AiChatScreen`.

## 2. Results & Test/Detekt Status
- **`powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\ci_check.ps1`** (sau chỉnh sửa code/resource cuối cùng, bao gồm bản vá cold-start `MobileAdsInitCoordinator` + reactive kill switch): **Exit `0`** (`226.7s`):
  - `[PASS] 1. Git Hygiene - Clean tracked and staged paths`
  - `[PASS] 2. Secret Scan - 2221 added line(s) clean`
  - `[PASS] 3. XML & Locale Parity - 1033 strings synced across 5 locales`
  - `[PASS] 4. Gradle CI Suite - JUnit: 391 tests, 0 failures, 0 errors, 0 skipped` (gồm `:app:detekt` 0 issues, `:app:lintDebug` 0 lỗi mới, `:app:testDebugUnitTest`, `:app:assembleDebug`).
- **Kiểm chứng thiết bị thật `528d39bc` + Firebase Remote Config Console (`canlua-3995f`):**
  - Kịch bản 1 (`Config Version 9`, `ads_kill_switch = true`): tải xuống `frc_*_firebase_activate.json` và `NativeAdLoader` hủy/khóa toàn bộ ad (`Ads disabled (premium or kill switch); destroying all ads.`).
  - Kịch bản 2 (`Config Version 10`, `ads_kill_switch = false`, `baseline/control`): sau khi sửa cold-start `AdConsentManager` (poll + retry `MobileAdsInitCoordinator` kèm `AdConsentManagerInitTest`) và `FirebaseRemoteConfigManager` (`VALUE_SOURCE_STATIC` guard + debug fetch interval `0s` + log `RemoteConfigAds`), cold start trên `528d39bc` không còn warning thiếu key, `AdConsentManager` đạt `Ready`, và `AdTelemetry` ghi nhận `canlua_ad_request` + `canlua_ad_load_result` (`status=loaded`, `CARD_LIST` `1212ms` `"Test Ad: Flood-It!"`, `INTERSTITIAL` `1426ms`, `experiment_id=baseline`, `variant_id=control`, `kill_switch=false`, `is_fallback_config=false`).
- **Chưa chạy:** Macrobenchmark cuộn/frame timing tương tác đầy đủ và SonarQube scan (chưa cài `sonar` CLI trên máy).

## 3. Lessons Learned
- `AdPlacementPolicy.shouldShowInterstitial` khi `lastShownMs == 0L` và `sessionStartedMs == 0L` cần suy ra cooldown mặc định theo vai trò (`traderCooldownMs` vs `farmerCooldownMs`), nếu không Trader bị chặn nhầm bởi ngưỡng `farmerCooldownMs` (180s < 240s).
- Android Gradle `com.android.libraries.ads.mobile.sdk:1.7.0` đặt tên tham số `AdEventCallback.onAdPaid(value: AdValue)` nên override giữ đúng tên `value` để tránh compiler warning.
- Compose Detekt rule yêu cầu dùng `rememberUpdatedState` cho lambda parameter (`onDismiss`, `onNavigateToScale`) dùng trong `LaunchedEffect`.

## 4. Technical Debt / `shortcut:` ledger
- `shortcut: 1 ADMOB_NATIVE_UNIT_ID dùng chung cho cả 6 NativeAdPlacement trong app/build.gradle.kts; tách Ad Unit ID riêng theo vị trí trên AdMob Console trước khi đo eCPM M4.`
- `shortcut: RewardLedgerStore hiện chỉ mới lưu local trong SharedPreferences (PrefsRewardLedgerStore) với rewardedEnabled = false; khi mở tính năng thưởng ở M4 cần nối server/billing verification và chính sách quyền lợi rõ ràng trước khi bật flag.`
- `shortcut: Play Billing v7+ trên PremiumScreen chưa nối backend hoàn chỉnh; giữ nguyên phạm vi hiện có.`
- `shortcut: Chưa đo live TTID/TTFD/frame timing trên thiết bị vật lý 528d39bc do màn hình đang tắt trong phiên.`

## 5. Next Steps
1. Review diff trên nhánh `feature/ux-motion-ads-upgrade` và chạy thử trên thiết bị `528d39bc` để kiểm tra thị giác motion, TalkBack, `ANIMATOR_DURATION_SCALE = 0`, và đo baseline `14` ngày.
2. Cấu hình `ads_kill_switch` (`Boolean`) và `ads_config_json` (`String`, `config_version >= 1`) trên Firebase Remote Config Console trước khi mở thí nghiệm M4/M5 có kiểm soát.
3. Commit/push khi người dùng xác nhận sẵn sàng.
