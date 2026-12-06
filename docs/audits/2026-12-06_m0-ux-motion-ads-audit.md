# M0 Audit & Baseline: UX, Motion, Hiệu năng và Monetization (`appCanLua`)

> **Ngày khảo sát:** 06/12/2026  
> **Nhánh làm việc:** `feature/ux-motion-ads-upgrade`  
> **Trạng thái:** Đã hoàn tất khảo sát M0 trên mã nguồn và toolchain thật; sẵn sàng làm cơ sở triển khai M1–M3 và thí nghiệm M4–M5.

---

## 1. Hồ sơ Ứng dụng & Tech Stack Thực tế

| Hạng mục | Giá trị xác minh trong repo |
| - | - |
| **Application ID** | `com.giathinh.canlua` (`app/build.gradle.kts:64`) |
| **Loại ứng dụng** | Tiện ích nông nghiệp / Sổ cân lúa, tính quyết toán tài chính (`RiceSettlement`), giá thị trường & tin tức, bản đồ điểm thu mua (Trader), trợ lý AI (`AiChat`) |
| **Vai trò người dùng** | 2 vai trò: `FARMER` (4 tab chính) và `TRADER` (5 tab chính) (`ui/navigation/BottomNavItem.kt`, `AppNavHost.kt`) |
| **UI Framework** | Jetpack Compose + Material 3 (`composeBom = 2026.11.01`, `material3 = 1.5.0`) + 3 layout XML cho `NativeAdView` (`res/layout/view_native_ad*.xml`) |
| **Ngôn ngữ & SDK** | Kotlin `2.4.21`, AGP `9.3.3`, Gradle `9.5.1`, `minSdk = 24`, `targetSdk = 37`, `compileSdk = 37.1` (`gradle/libs.versions.toml`, `app/build.gradle.kts`) |
| **Đa ngôn ngữ** | 5 locale đồng bộ 100%: `values` (vi), `values-en`, `values-km`, `values-lo`, `values-zh-rCN` (1025 keys, 0 plurals) |
| **Kiến trúc & Lưu trữ** | Single-Activity (`MainActivity`: `AppCompatActivity` + `AppNavHost`) + MVVM + Hilt (`2.60.1`) + Room (`2.8.5`, DB v21, WAL) + WorkManager (`2.12.0`) + Offline-first Firestore Sync + Supabase REST |
| **Quảng cáo & Consent** | Google Mobile Ads Next-Gen SDK (`com.google.android.libraries.ads.mobile.sdk:ads-mobile-sdk:1.7.0`) + UMP (`user-messaging-platform:4.0.0`) |
| **Telemetry & Config** | Firebase BOM `35.2.0` (`analytics`, `crashlytics`, `perf`) + Firebase Remote Config `24.0.1` + `ProfileInstaller 1.4.1` |
| **Chất lượng tĩnh** | Detekt `2.0.0-alpha.6` + `compose-rules-detekt:0.6.8` + Android Lint (`abortOnError = true`, `app/lint-baseline.xml`) |

---

## 2. Bản đồ Chủ sở hữu (State, Motion, Ads, Telemetry, Entitlement)

| Thành phần | File chủ quản | Vai trò hiện tại & điểm cần nâng cấp |
| - | - | - |
| **Bootstrap & Splash** | `CanLuaApplication.kt`, `MainActivity.kt` | Khởi tạo AppCheck, Analytics, `PremiumState`, RemoteConfig, `AdConsentManager.gatherConsent`, `InterstitialAdManager.startObserving`. Thiếu `reportFullyDrawn()` (TTFD) và lifecycle foreground/background cho boundary phiên 30 phút. |
| **Navigation & Back** | `ui/navigation/AppNavHost.kt`, `NavSafeExt.kt`, `NavTransitions.kt`, `MainScreen.kt` | Có `navigateSingleTop` / `safePopBackStack`, nhưng `FarmerProfileScreen.kt:284,337,344` và `RiceMapScreen.kt:322` vẫn gọi `navController.navigate(...)` thô; `DURATION_SCREEN_MS = 280` vượt khung 180–240 ms. |
| **Motion Tokens** | `ui/motion/AppMotion.kt` | Có `LocalReducedMotion`, `pressScale`, `AppMotion`. Thiếu `rememberDelayedLoading` (150–200 ms chỉ trì hoãn indicator, không trì hoãn dữ liệu). |
| **Feedback & Undo** | `ui/feedback/AppToast.kt` | Có `AppToastController`, swipe dismiss, `LiveRegionMode.Polite`. Thiếu phân biệt `isUndo` + `UndoWindowTracker` để chặn interstitial chen vào cửa sổ Undo, và nút action chưa khóa minWidth 48dp. |
| **Luồng Tạo phiếu** | `MainScreen.kt:505-570`, `CreateCardDialog.kt:432-457`, `CardListViewModel.kt:157-214` | **P0:** Báo thành công, cộng quota, log analytics và gọi `maybeShow(CARD_CREATED)` ngay trước khi `createCardWithDeposit` hoàn tất; chưa chặn double-submit. |
| **Chi tiết phiếu** | `CardDetailScreen.kt:633-798`, `CardDetailViewModel.kt:80-190` | **P0:** Bỏ qua `CardMutationResult` từ `SyncableCardRepository`, báo toast thành công giả trước khi lưu DB, nuốt lỗi GPS, gọi interstitial trước khi `setCardLocked` xác nhận lưu xong, thiếu Undo khi xóa bao lúa. |
| **Nhập cân** | `WeightInputScreen.kt:138,254-265` | **P0:** Ép 60Hz qua `RequestLowRefreshRate()` và dùng `delay(350L)` ẩn bảng cân sau `ShimmerBox` dù dữ liệu đã sẵn sàng. |
| **Thị trường** | `MarketScreen.kt:253-270` | **P1:** Dùng `snackbarHostState.showSnackbar(it)` làm `BidEditorSheet` treo ~4s trước khi đóng rồi bật interstitial. |
| **Quảng cáo & Consent** | `ads/AdConsentManager.kt`, `ads/AdPlacementPolicy.kt`, `ads/InterstitialAdManager.kt`, `ads/NativeAdLoaderManager.kt` | **P0:** Thiếu chặn phiên đầu, cadence hiện tại = 2 (`< 3`), max/session = 4 (`> 2`), thiếu trần 24h (`<= 4`), tính cooldown từ lúc `show` thay vì `dismiss`/đầu phiên, mất state khi rotation/process restart, thiếu expiry check (60m), thiếu khóa fullscreen toàn cục, thiếu `onAdPaid(AdValue)`, thiếu kill switch & schema config có version; Native chèn sau mục 2–3 thay vì ≥ 8 mục. |
| **Entitlement & Config** | `util/PremiumState.kt`, `util/FirebaseRemoteConfigManager.kt` | `PremiumState` dùng `SafeEncryptedSharedPreferences` + chống lùi đồng hồ. `FirebaseRemoteConfigManager` chưa có key kill switch / JSON config cho ads; Play Billing v7+ trên `PremiumScreen.kt` chưa nối backend. |
| **Telemetry & Hiệu năng** | `util/AnalyticsHelper.kt`, `util/PerformanceTracker.kt` | `PerformanceTracker` hardcode ngưỡng slow frame `> 16ms` (sai trên 120Hz) và chưa tính `p50/p95/p99`. `AnalyticsHelper` chưa có funnel ads, `canlua_ad_paid`, `traffic_env` tách QA/Prod. |

---

## 3. Baseline Hiện trạng & Môi trường Xác minh

### 3.1 Build, Lint, Detekt & Unit Tests
- **Stage 1–3 (`scripts/ci_check.ps1`):** PASS (Git hygiene sạch; 0 secret patterns; 5-locale XML parity `1025` strings khớp 100%).
- **Lỗi cache Gradle có sẵn trên máy (Pre-existing Host Toolchain Issue):** Lần chạy đầu `ci_check.ps1` lỗi ở Stage 4 do thư mục giải nén `C:\Users\Abc\.gradle\wrapper\dists\gradle-9.5.1-bin\iq79hdu3mqx29lgffhp8bfmx\gradle-9.5.1\lib` thiếu `ant-1.10.15.jar`. Sau khi xóa riêng thư mục giải nén lỗi và cho Gradle tải/giải nén lại:
  - `.\gradlew.bat testDebugUnitTest --no-daemon --max-workers=2 --console=plain` → **PASS** (`BUILD SUCCESSFUL in 2m 52s`, **42 suites, 368 tests, 0 failures, 0 errors, 0 skipped**).
- **SonarQube (`@[plugin:sonarqube]`):** Máy chưa cài `sonar` CLI (`NO_SONAR_CLI`), chưa có `sonar-project.properties` và chưa có SonarQube MCP server → ghi nhận trạng thái chưa khả dụng.
- **Lint baseline tồn đọng (`app/lint-baseline.xml`):** 27 errors / 215 warnings từ các giai đoạn trước (được giữ nguyên phạm vi).

### 3.2 Thiết bị Kiểm thử Hiện có (`adb`)
- **Thiết bị:** `528d39bc` — Xiaomi `2210132C` (`nuwa`, `SM8550`), Android 17 (`SDK 37`).
- **Màn hình & Hệ thống:** `1440×3200`, LTPO `120.0 Hz` (modes: 24/30/40/60/120 Hz), `animator_duration_scale = 0.5`, `font_scale = 1.0`, bản cài sẵn `com.giathinh.canlua` `v1.0.111` (`DEBUGGABLE`).
- **Ghi chú đo thực tế:** Màn hình thiết bị đang tắt (`state OFF`) khi khảo sát M0 nên chưa chạy benchmark tương tác/Macrobenchmark trên thiết bị trong phiên này (không bịa số đo TTID/TTFD hay RAM).

---

## 4. Event Dictionary & Quy tắc Đo lường Thí nghiệm

### 4.1 Định nghĩa Cohort & Thí nghiệm
- **Cửa sổ doanh thu:** `D7` = tổng ngày 0–7, `D28` = tổng ngày 0–28 theo múi giờ `Asia/Ho_Chi_Minh`. Không ghi cohort chưa đủ tuổi là `0`; không gọi doanh thu quan sát D7/D28 là LTV hoàn chỉnh.
- **Mẫu số chính (Intention-to-Treat):** Toàn bộ người dùng hợp lệ được gán nhánh (kể cả doanh thu `0` và người đã rời app).
- **Retention:** `D1` / `D7` / `D28` exact-day retention tính theo ngày dương lịch chính xác; tách biệt khỏi rolling retention.
- **Điều kiện không suy giảm dự thảo:** `D7 retention` và `task completion` không giảm quá `1 điểm phần trăm`; `p95 startup` không tăng quá `5%`.

### 4.2 Schema Event (`canlua_*` — không trùng `ad_impression` tự động của Firebase/AdMob SDK)
Mọi event ads/thí nghiệm đều kèm tham số ngữ cảnh: `traffic_env` (`debug_qa` | `prod`), `experiment_id`, `variant_id`, `config_version`, `kill_switch`, `session_number`, `role` (`FARMER` | `TRADER`).

| Event | Trigger | Tham số tối thiểu |
| - | - | - |
| `canlua_task_outcome` | Kết thúc tác vụ cốt lõi (`card_created`, `card_locked`, `bid_published`) | `task_type`, `task_id`, `outcome` (`success`/`failure`), `duration_ms`, `error_code` |
| `canlua_ad_opportunity` | Tại điểm nghỉ/slot xét điều kiện hiển thị | `format`, `placement`, `opportunity_id`, `eligible` (`true`/`false`), `block_reason` |
| `canlua_ad_request` | Bắt đầu gửi load request tới SDK | `format`, `placement`, `ad_unit_scope` |
| `canlua_ad_load_result` | Callback `onAdLoaded` / `onAdFailedToLoad` | `format`, `placement`, `status` (`loaded`/`no_fill`/`error`), `latency_ms`, `error_code` |
| `canlua_ad_show` | SDK xác nhận `onAdShowedFullScreenContent` | `format`, `placement`, `opportunity_id` |
| `canlua_ad_impression_diag` | Callback `onAdImpression` (tách riêng với `ad_impression` SDK) | `format`, `placement`, `opportunity_id` |
| `canlua_ad_dismiss` | Đóng fullscreen (`onAdDismissedFullScreenContent`) | `format`, `placement`, `opportunity_id`, `cooldown_anchor` |
| `canlua_ad_paid` | Callback `onAdPaid(AdValue)` | `format`, `placement`, `value_micros`, `value_standard`, `currency_code`, `precision_type`, `is_revenue_exact`, `ad_source_name`, `adapter_class`, `dedup_id` |
| `canlua_reward_grant` | Cấp thưởng idempotent qua `RewardLedgerStore` | `placement`, `transaction_id`, `reward_type`, `amount`, `status` (`granted`/`duplicate_ignored`) |

---

## 5. Dữ liệu Còn thiếu / Cần Chốt Trước M4–M5 (Unknowns)
1. **Chưa có số liệu baseline kinh doanh:** D1/D7/D28 retention, task completion rate, eCPM theo vị trí và CAC/chi phí biến đổi (AI OpenRouter, Supabase/Firebase) → chỉ kết luận về doanh thu cho đến khi có bảng chi phí thật.
2. **Ad Unit IDs hiện tại:** `app/build.gradle.kts` mới cấu hình 1 `ADMOB_NATIVE_UNIT_ID` dùng chung cho 6 slot `NativeAdPlacement` và 1 `ADMOB_INTERSTITIAL_UNIT_ID`. Để đo eCPM/show rate từng placement ở M4, cần tách Ad Unit ID riêng trên AdMob Console theo placement.
3. **Play Billing & Rewarded Policy:** `PremiumScreen.kt` chưa nối Play Billing v7+ thực tế; chưa có chính sách quyền lợi cho `Rewarded` nên giữ `rewardedEnabled = false` theo đúng kế hoạch.
4. **Remote Config Live Values:** Cần cấu hình `ads_kill_switch` và `ads_config_json` trên Firebase Console khi triển khai thí nghiệm M4.

---

## 6. Backlog Sắp Thứ tự Rủi ro (P0 → P1 → P2)

| Hạng mục | Milestone | Mức | Cổng |
| - | - | - | - |
| Khôi phục Gradle cache & thiết lập Event Dictionary | M0 | P0 | G0 |
| Sửa báo thành công giả & chống submit trùng (Tạo phiếu, Chi tiết phiếu, Đăng giá) | M1 | P0 | G1 |
| Cửa sổ `UndoWindowTracker`, `rememberDelayedLoading`, debounce search, `CardListViewModel.onCleared` | M1 | P0 | G1 |
| Sửa `NativeAdView` XML `minHeight >= 48dp`, `@string/ad_icon_content_desc`, chừa vùng AdChoices + 5-locale strings | M1 | P0 | G2 |
| Gỡ `RequestLowRefreshRate()` và `delay(350L)` chặn dữ liệu ở `WeightInputScreen` | M2 | P0 | G7 |
| Chuẩn hóa Motion Tokens 80–240ms, `reportFullyDrawn()`, `navigateSingleTop`, `PerformanceTracker` p50/p95/p99 | M2 | P1 | G3, G7 |
| `AdEffectiveConfig` + Remote Config validation/kill switch + fallback bảo thủ | M3 | P0 | G9 |
| `AdExposureStore` bền vững (phiên 1 chặn, ≥3 tác vụ, 180s từ dismiss/đầu phiên, ≤2/phiên, ≤4/24h, boundary 30m, clock guard) | M3 | P0 | G4 |
| Global fullscreen lock, opportunity token, expiry 60m, `onAdShowedFullScreenContent` cap count, `onAdPaid`, `RewardLedgerStore`, UMP in-flight guard | M3 | P0 | G4, G5, G6 |
| Cập nhật Native slot ≥ 8 mục & bỏ ad màn chào rỗng AI Chat (`allowWelcomeSlot = false`) | M3 | P1 | G4 |
| Chạy thí nghiệm A/B E1–E5 & tối ưu floor/mediation/Baseline Profile trên thiết bị thực | M4–M5 | P1/P2 | G8 |
