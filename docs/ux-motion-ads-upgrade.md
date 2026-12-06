# Kế hoạch Nâng cấp UX, Motion, Hiệu năng & Monetization (`appCanLua`)

## Overview
Nâng cấp ứng dụng Android Kotlin `com.giathinh.canlua` ("Cân Lúa") theo lộ trình chuẩn hóa độ tin cậy phản hồi thao tác (M1), chuyển động có chủ đích & hiệu năng khung hình (M2), và bộ điều phối quảng cáo an toàn đo lường doanh thu theo cohort (M3), làm nền tảng cho A/B testing (M4) và tối ưu eCPM (M5).

## Project Type
`MOBILE` (Android Native — Kotlin, Jetpack Compose, Material 3, XML `NativeAdView`, Hilt, Room, Firebase, Google Mobile Ads Next-Gen SDK `1.7.0`, UMP `4.0.0`).

## Success Criteria
1. **G0:** Build & `testDebugUnitTest` chạy sạch (`368/368` baseline), có tài liệu audit M0 và Event Dictionary đầy đủ.
2. **G1 (Đúng nghiệp vụ):** Không báo thành công giả trước khi Room DB lưu xong; chống bấm gửi trùng; giữ dữ liệu khi lỗi; có cửa sổ `Undo` thật cho xóa phiếu/xóa bao; không đặt interstitial ở `CARD_CREATED` hay đè lên `Undo`.
3. **G2 (Accessibility):** `NativeAdView` CTA đạt `>= 48dp`, không hardcode chuỗi/contentDescription, chừa góc AdChoices, 5 locale đồng bộ 100%, mọi luồng hoạt động ở `ANIMATOR_DURATION_SCALE = 0`.
4. **G3 & G7 (Motion & Hiệu năng):** Tokens chuyển động trong khung `80–240 ms`; không ép `60Hz` (`RequestLowRefreshRate` gỡ bỏ); không `delay(350L)` chặn dữ liệu bảng cân; có `reportFullyDrawn()` và `p50/p95/p99` frame timing theo chu kỳ màn hình thực.
5. **G4, G5, G6, G9 (Ads & Telemetry):** Phiên đầu không fullscreen; interstitial ≥ 3 tác vụ hoàn tất, cooldown ≥ 180s (Trader 240s) tính từ `dismiss` hoặc đầu phiên, ≤ 2/phiên, ≤ 4/24h trượt, boundary 30 phút background, bền vững qua rotation/process restart, bảo vệ lùi đồng hồ; Native sau ≥ 8 mục; Rewarded/Banner/App-open mặc định `OFF`; thu `onAdPaid` (`valueMicros`, `currencyCode`, `precisionType`, dedup) + kill switch & fallback.
6. **Gate cuối:** `scripts/ci_check.ps1` đạt `PASS` cả 4 Stage (Git hygiene, Secret scan, 5-locale XML parity, Detekt + Lint + Unit Tests + Debug APK).

## Tech Stack
- **UI & Motion:** Jetpack Compose BOM `2026.11.01`, Material 3 `1.5.0`, Navigation Compose `2.10.2`, `AppMotion` / `NavTransitions`.
- **Ads & Consent:** `com.google.android.libraries.ads.mobile.sdk:ads-mobile-sdk:1.7.0`, `com.google.android.ump:user-messaging-platform:4.0.0`.
- **Telemetry & Config:** Firebase Analytics, Crashlytics, Performance (`FrameMetricsAggregator`), Firebase Remote Config `24.0.1`.

## File Structure
- `docs/audits/2026-12-06_m0-ux-motion-ads-audit.md` — Tài liệu M0 Audit, Event Dictionary, Unknowns & Backlog.
- `docs/ux-motion-ads-upgrade.md` — Kế hoạch gốc theo dõi tiến độ triển khai.
- `app/src/main/java/com/giathinh/canlua/ui/motion/AppMotion.kt` — Motion tokens & `rememberDelayedLoading`.
- `app/src/main/java/com/giathinh/canlua/ui/feedback/AppToast.kt` — `UndoWindowTracker` & `undo(...)`.
- `app/src/main/java/com/giathinh/canlua/ui/viewmodel/CardListViewModel.kt`, `CreateCardDialog.kt`, `MainScreen.kt`, `CardListScreen.kt` — Luồng tạo/xóa/tìm kiếm phiếu cân an toàn.
- `app/src/main/java/com/giathinh/canlua/ui/viewmodel/CardDetailViewModel.kt`, `CardDetailScreen.kt` — Luồng sửa/thanh toán/khóa/xóa bao kèm `CardMutationResult` & `Undo`.
- `app/src/main/java/com/giathinh/canlua/ui/screen/market/MarketScreen.kt`, `WeightInputScreen.kt`, `FarmerProfileScreen.kt`, `RiceMapScreen.kt`, `AiChatScreen.kt` — Sửa UX, motion, gỡ ép 60Hz/delay 350ms, nâng chuẩn điều hướng.
- `app/src/main/java/com/giathinh/canlua/util/PerformanceTracker.kt`, `AnalyticsHelper.kt`, `FirebaseRemoteConfigManager.kt` — p50/p95/p99 frame stats, telemetry ads, Remote Config ads schema & kill switch.
- `app/src/main/java/com/giathinh/canlua/ads/` — `AdEffectiveConfig.kt`, `AdExposureStore.kt`, `RewardLedgerStore.kt`, `AdTelemetryLogger.kt`, `AdPlacementPolicy.kt`, `InterstitialAdManager.kt`, `NativeAdLoaderManager.kt`, `AdConsentManager.kt`.
- `app/src/main/res/layout/view_native_ad*.xml` & `app/src/main/res/values*/strings.xml` (5 locales).
- `app/src/test/java/com/giathinh/canlua/...` — Bộ unit tests xác minh toàn bộ hành vi M1–M3.

## Task Breakdown
- [x] **M0.1** (`devops` / `mobile-developer`): Khôi phục cache Gradle 9.5.1 & xác nhận baseline `testDebugUnitTest` (`42 suites, 368 tests, 0 failures`).
- [x] **M0.2** (`project-planner` / `mobile-developer`): Xuất tài liệu M0 Audit, Event Dictionary & Backlog → Verify: file `docs/audits/2026-12-06_m0-ux-motion-ads-audit.md` đầy đủ đường dẫn thực tế.
- [x] **M1.1** (`mobile-developer` / `hieu-ung-nangcao`): Chuẩn hóa `AppMotion` (`rememberDelayedLoading`) & `AppToast` (`UndoWindowTracker`, `48dp` action) → Verify: `AppToastControllerTest`.
- [x] **M1.2** (`mobile-developer`): Sửa phản hồi thật, chống double-submit, giữ input khi lỗi và bỏ `CARD_CREATED` interstitial trên `CardListViewModel`, `CreateCardDialog`, `MainScreen`, `CardDetailViewModel`, `CardDetailScreen`, `MarketScreen` → Verify: `CardListViewModelTest`, `CardDetailViewModelTest`.
- [x] **M1.3** (`mobile-developer`): Sửa `view_native_ad*.xml` (A11y + 48dp + AdChoices) & đồng bộ 5-locale `strings.xml` → Verify: Stage 3 `ci_check.ps1` + `lintDebug`.
- [x] **M2.1** (`mobile-developer` / `hieu-ung-nangcao`): Gỡ `RequestLowRefreshRate()` và `delay(350L)` khỏi `WeightInputScreen`, tinh chỉnh `NavTransitions` (180–240ms), `reportFullyDrawn()`, `navigateSingleTop`, và `PerformanceTracker` p50/p95/p99 → Verify: `PerformanceTrackerTest`.
- [x] **M3.1** (`mobile-developer`): Tạo `AdEffectiveConfig`, `AdExposureStore`, `RewardLedgerStore`, `AdTelemetryLogger` và tích hợp `FirebaseRemoteConfigManager` + `AnalyticsHelper` → Verify: `AdConfigAndRewardLedgerTest`.
- [x] **M3.2** (`mobile-developer`): Nâng cấp `AdPlacementPolicy`, `InterstitialAdManager`, `NativeAdLoaderManager`, `AdConsentManager`, `AiChatScreen`, `AdsModule`, `MainActivity` → Verify: `AdPlacementPolicyTest`, `InterstitialAdManagerTest`, `NativeAdLogicTest`, `AiChatAdPlacementTest`.
- [ ] **M4–M5 (Chuẩn bị ngoài phiên code):** Bật thí nghiệm A/B có kiểm soát (`E1`–`E5`) trên Firebase Remote Config sau khi thu thập đủ 7–14 ngày baseline.

## Phase X: Final Verification
- [x] `powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\ci_check.ps1` (Exit=0, Stages 1–4 PASS, 2221 dòng diff sạch secret, 1033 strings/5 locales, Detekt 0 lỗi, Lint 0 lỗi mới, JUnit `391 tests, 0 failures, 0 errors, 0 skipped`, sinh Debug APK thành công trong `226.7s`).
- [x] Kiểm chứng trực tiếp trên thiết bị `528d39bc` + Firebase Remote Config `canlua-3995f` (`Config Version 9` `ads_kill_switch=true` khóa ads, `Config Version 10` `baseline/control` tải thành công quảng cáo test `CARD_LIST` `1212ms` & `INTERSTITIAL` `1426ms`, logcat `RemoteConfigAds` + `AdConsentManager` + `AdTelemetry` sạch cảnh báo).
