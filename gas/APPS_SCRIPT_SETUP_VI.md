# Thiết lập Google Apps Script

Ba file dưới đây thuộc ba dự án Apps Script riêng. Mỗi dự án triển khai một Web App/trigger theo entry point riêng; không dán chung vì proxy và Telegram webhook đều có `doPost`.

`tools/telegram_webhook.js` là bản tương thích của webhook dưới `gas/`. Hãy dùng file trong `gas/` làm nguồn chính và giữ hai bản đồng nhất khi sửa.

| Dự án | File nguồn | Mục đích |
| --- | --- | --- |
| Proxy ứng dụng | `gas/privateKeyAPi.js` | AI, thời tiết và thông báo feedback |
| Telegram webhook | `gas/telegram_webhook.js` | Nhận admin Reply và ghi trả lời vào Firestore |
| Đồng bộ giá lúa | `gas/supabase_price_sync.js` | Đọc Google Sheet và upsert bảng `rice_prices` |

Trong từng dự án, mở **Project Settings → Script properties** và tạo đúng tên thuộc bảng dưới đây. Nhập giá trị trong trình chỉnh sửa Apps Script, không đặt vào file mã nguồn hoặc log.

## Proxy ứng dụng

| Script Property | Kiểu/nguồn | Bắt buộc |
| --- | --- | --- |
| `FIREBASE_WEB_API_KEY` | Firebase Web API key của cùng Firebase project; đây là API key của ứng dụng Firebase, không phải private key của service account | Có |
| `PROJECT_ID` | Firebase/Google Cloud project ID | Khi bật thông báo feedback qua Telegram |
| `OPENROUTER_API_KEY` | OpenRouter API key | Khi dùng AI |
| `OPENWEATHER_API_KEY` | OpenWeather API key | Khi dùng thời tiết |
| `TELEGRAM_BOT_TOKEN` | Token bot Telegram | Khi gửi Telegram |
| `TELEGRAM_ADMIN_CHAT_ID` | Chat ID nhận thông báo | Khi gửi Telegram |
| `FIRESTORE_USE_SCRIPT_OAUTH` | Chuỗi `true` hoặc `false`; mặc định không cần tạo | Chỉ bật nếu Firestore từ chối Firebase ID token do App Check/rules |

Proxy xác thực Firebase ID token qua Firebase Authentication trước mỗi action. Với `telegram_feedback`, proxy đọc document `feedbacks/{feedbackId}` rồi so sánh `userId` lưu trong document với UID đã xác thực; tên, vai trò và nội dung gửi Telegram lấy từ document đó, không lấy từ body do client tự khai.

Mặc định Firestore GET dùng chính Firebase ID token của người gửi để giữ nguyên Firestore rules. Chỉ khi đã xác nhận request này bị App Check chặn ngoài dự kiến, có thể đặt `FIRESTORE_USE_SCRIPT_OAUTH=true`. Chế độ này dùng OAuth của Apps Script **chỉ cho GET document**. Script vẫn kiểm tra `userId` bằng UID đã xác thực và không tự chuyển chế độ khi request lỗi. Không bật chế độ này để vượt qua ownership rules bị cấu hình sai. Hãy triển khai Web App chạy dưới danh nghĩa chủ sở hữu và cấp cho tài khoản chạy script quyền Firestore đọc tối thiểu như `roles/datastore.viewer`. Trong `appsscript.json`, khai báo các scope cần thiết:

```json
{
  "oauthScopes": [
    "https://www.googleapis.com/auth/script.external_request",
    "https://www.googleapis.com/auth/datastore"
  ]
}
```

Việc xác thực Firebase ID token qua `accounts:lookup` cũng có thể bị ảnh hưởng bởi cấu hình App Check enforcement của Firebase Authentication. Kiểm tra riêng luồng đó trong môi trường thật; không tắt enforcement chỉ để làm proxy hoạt động.

`APP_HANDSHAKE_TOKEN` không được proxy hiện tại dùng. `FIREBASE_WEB_API_KEY` cũng không thay cho các trường service account bên dưới.

## Telegram webhook

| Script Property | Kiểu/nguồn | Bắt buộc |
| --- | --- | --- |
| `TELEGRAM_BOT_TOKEN` | Token của bot gửi thông báo | Có |
| `TELEGRAM_ADMIN_CHAT_ID` | Chat ID mà bot đang gửi thông báo; giữ nguyên giá trị đã dùng | Có |
| `TELEGRAM_ADMIN_USER_ID` | Telegram user ID được phép Reply; trong chat riêng có thể để trống để dùng `TELEGRAM_ADMIN_CHAT_ID` | Chỉ bắt buộc nếu admin Reply trong group |
| `TELEGRAM_WEBHOOK_PATH_SECRET` | Một chuỗi ngẫu nhiên độc lập, tối thiểu 32 ký tự ASCII gồm chữ, số, `_` hoặc `-` | Có |
| `PROJECT_ID` | Project ID lấy từ service account JSON | Có |
| `CLIENT_EMAIL` | `client_email` trong service account JSON | Có |
| `PRIVATE_KEY` | `private_key` trong service account JSON, nhập PEM có xuống dòng thật hoặc dạng `\n` | Có |
| `PRIVATE_KEY_ID` | ID của private key | Không dùng; không cần tạo |
| `CLIENT_ID`, `AUTH_URI`, `TOKEN_URI` | Các trường khác trong JSON service account | Không cần cho JWT flow này |

Không cần thêm `FIREBASE_WEB_API_KEY` vào webhook. `PROJECT_ID`, `CLIENT_EMAIL`, `PRIVATE_KEY` phải cùng một service account; cấp quyền ghi Firestore cần thiết cho tài khoản này. Chỉ dùng file JSON tải từ Firebase Console. Không dùng giá trị API key Firebase thay private key.

1. Tạo `TELEGRAM_WEBHOOK_PATH_SECRET` bằng bộ sinh số ngẫu nhiên mật mã, ít nhất 32 ký tự. Không tái sử dụng `APP_HANDSHAKE_TOKEN` và không gửi path này trong ảnh chụp, log hoặc chat.
2. Triển khai Web App chạy với tài khoản chủ sở hữu. Chọn quyền truy cập **Anyone / Mọi người** để Telegram và proxy ứng dụng gọi được endpoint. Proxy vẫn yêu cầu Firebase ID token.
3. Chạy `setTelegramWebhook()` một lần trong Apps Script editor. Hàm đăng ký URL `/exec/<secret>` qua Telegram API và chỉ ghi thành công/thất bại, không ghi URL hay path vào log.
4. Khi đổi secret, chạy hàm đăng ký lại. URL path là thông tin bí mật; đừng ghi lại toàn bộ webhook URL.

Apps Script không cung cấp webhook HTTP headers cho `doPost`. Webhook vì vậy kiểm tra chính xác `e.pathInfo`, chat ID, admin user ID, sender là bot hiện tại, mẫu thông báo chính thức và Telegram `code` entity bao trọn Ref. Bộ lọc chấp nhận cả mẫu footer cũ có code entity để Reply đang chờ vẫn dùng được. Firestore PATCH dùng `currentDocument.exists=true` và chỉ cập nhật `replyText`, `replyTimestamp`, `isReadByUser`.

## Đồng bộ giá lúa

| Script Property | Kiểu/nguồn | Bắt buộc |
| --- | --- | --- |
| `SPREADSHEET_ID` | ID trong URL Google Sheet đang chứa tab `Prices` | Có |
| `SUPABASE_URL` | URL project Supabase | Có |
| `SUPABASE_PUBLISHABLE_KEY` | Supabase publishable key; chỉ gửi trong header `apikey` ở chế độ khuyến nghị | Có ở chế độ khuyến nghị |
| `SUPABASE_GAS_KEY` | Khóa riêng dành cho Apps Script; được gửi trong header `x-gas-key` | Có ở chế độ khuyến nghị |
| `SUPABASE_ANON_KEY` | Tên cũ cho anon key, dùng cùng `SUPABASE_GAS_KEY` khi giữ nguyên cấu hình header cũ | Tùy chọn thay thế |
| `SUPABASE_SECRET_KEY` | Supabase secret key hiện hành, gửi bằng `apikey` trong chế độ chuyển tiếp | Tùy chọn thay thế |
| `SUPABASE_SERVICE_ROLE_KEY` | Service role key của cấu hình cũ; chỉ dùng trong quá trình chuyển đổi nếu chưa thể dùng policy `x-gas-key` | Tùy chọn thay thế |

Ưu tiên cấu hình `SUPABASE_PUBLISHABLE_KEY` cùng `SUPABASE_GAS_KEY`. Giữ policy RLS hiện có để kiểm tra `x-gas-key`; xác nhận policy cho phép thao tác `rice_prices` và xoay khóa ở cả Script Properties lẫn policy khi cần. File chỉ gửi publishable key trong header `apikey`, không gửi `Authorization: Bearer` trong chế độ này. Nếu một trong hai key bị thiếu, sync dừng với lỗi cấu hình thay vì dùng chế độ khác.

`SUPABASE_SECRET_KEY` hoặc `SUPABASE_SERVICE_ROLE_KEY` được hỗ trợ rõ ràng như chế độ chuyển tiếp nếu không khai báo cặp publishable + gas key. `SUPABASE_SECRET_KEY` chỉ được gửi qua `apikey`. `SUPABASE_SERVICE_ROLE_KEY` vẫn gửi cả `apikey` và `Authorization: Bearer` như cấu hình cũ. Đây là các key quyền cao. Chỉ lưu chúng trong Script Properties và không đưa vào app. Việc chọn chế độ diễn ra trước request. Lỗi HTTP không làm script thử lại bằng key quyền cao.

Sheet tiếp tục dùng tab `Prices`, dòng dữ liệu từ dòng 2 và các cột A–H theo thứ tự cũ: Date, Variety, PriceMin, PriceMax, Trend, Source, Region, RiceType. Hãy nhập giá bằng ô số trong Sheets để không phụ thuộc dấu thập phân theo locale. Giá phải là số dương hữu hạn và `PriceMin <= PriceMax`; dòng giá không hợp lệ bị bỏ qua. Cần một dòng hiện tại cho mỗi variety/region; ID deterministic trùng lặp làm sync dừng và yêu cầu bỏ dòng trùng. Tên cột Supabase, `active`, các trigger 30 phút/onEdit và handler `syncPricesToSupabase` được giữ nguyên. Script lock tránh trigger đồng thời ghi snapshot cũ đè lên dữ liệu mới. Trường `price_avg7d` tiếp tục nhận midpoint giá min/max như source cũ; script không tạo lịch sử 7 ngày.

## Triển khai và kiểm tra

- Khi cập nhật project đã tồn tại, sửa source trong đúng project và **Deploy → Manage deployments → Edit** deployment Web App đang dùng. Giữ URL `/exec` cũ để Remote Config `backend_proxy_url` không cần đổi. Nếu tạo deployment proxy mới, cập nhật `backend_proxy_url` trong Firebase Remote Config.
- Lần đầu chạy trigger setup của dự án rice sync bằng `setupTriggers()`; cấp quyền Sheets, external request và trigger khi Google yêu cầu. Không xóa trigger của handler khác trong cùng project.
- Kiểm tra cục bộ không gọi dịch vụ thật: `node gas/apps_script_self_check.js`.
- Kiểm tra thật sau khi nhập Script Properties: gọi proxy bằng user đăng nhập app; xác nhận ID token sai bị từ chối, feedback của owner gửi đúng nội dung, feedback ID của người khác bị từ chối; thử `openrouter/free` và thời tiết nếu đã bật.
- Trong Telegram, mở một thông báo feedback thật rồi dùng Reply từ đúng admin. Sau đó xác nhận `replyText` xuất hiện trong app và document cũ vẫn giữ nguyên các field khác.
- Với rice sync, chạy `syncPricesToSupabase()` sau khi đã chọn và kiểm tra RLS mode. Xác nhận log báo số dòng đồng bộ hoặc execution báo lỗi HTTP; không ghi credential hay response body ra log.

Không chạy setup helper hoặc triển khai thay bạn trong repo này. Các thao tác trên Apps Script, Telegram, Firebase và Supabase đều cần thực hiện trong tài khoản/project tương ứng.
