// =========================================================================
// GOOGLE APPS SCRIPT BACKEND PROXY FOR CANLUA APP
// =========================================================================

// Cấu hình Model mặc định cho OpenRouter.
// Chỉ dùng `openrouter/free` — router tự chọn model free còn available.
// Lý do: model này ổn định hơn so với các model `:free` cụ thể (chúng hay bị OpenRouter
// retire không báo trước), và router tự động route sang provider còn hoạt động.
var MODEL = "openrouter/free";

// Hàm Helper để chuẩn hóa định dạng trả về JSON
function jsonResponse(data) {
  var output = JSON.stringify(data);
  return ContentService.createTextOutput(output)
                       .setMimeType(ContentService.MimeType.JSON);
}

function escapeHtml(input) {
  return String(input || "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&#39;");
}

/**
 * Xác thực Firebase Auth ID Token qua Identity Toolkit `accounts:lookup`.
 * Yêu cầu `FIREBASE_WEB_API_KEY` trong Script Properties.
 */
function verifyFirebaseIdToken(idToken, scriptProperties) {
  if (!idToken || typeof idToken !== "string" || idToken.length < 20) {
    return null;
  }
  var webApiKey = scriptProperties.getProperty("FIREBASE_WEB_API_KEY");
  if (!webApiKey) {
    Logger.log("[GAS Proxy] Error: FIREBASE_WEB_API_KEY is missing in script properties.");
    return null;
  }
  var url = "https://identitytoolkit.googleapis.com/v1/accounts:lookup?key=" + encodeURIComponent(webApiKey);
  var resp = UrlFetchApp.fetch(url, {
    method: "POST",
    contentType: "application/json",
    payload: JSON.stringify({ idToken: idToken }),
    muteHttpExceptions: true
  });
  if (resp.getResponseCode() !== 200) {
    return null;
  }
  var data = JSON.parse(resp.getContentText());
  var user = data && data.users && data.users[0];
  return (user && user.localId) ? user.localId : null;
}

// ─── ĐIỂM TIẾP NHẬN YÊU CẦU GET (doGet) ──────────────────────────────────
// Lưu ý: Không truyền token qua URL query params để tránh lộ token trong log.
function doGet(e) {
  return jsonResponse({ error: "Use POST with Firebase idToken in JSON body." });
}

// ─── ĐIỂM TIẾP NHẬN YÊU CẦU POST (doPost) ────────────────────────────────
function doPost(e) {
  try {
    var scriptProperties = PropertiesService.getScriptProperties();
    var postData = JSON.parse((e && e.postData && e.postData.contents) ? e.postData.contents : "{}");

    // 1. Xác thực người dùng bằng Firebase ID Token (thay cho static APP_HANDSHAKE_TOKEN)
    var uid = verifyFirebaseIdToken(postData.idToken, scriptProperties);
    if (!uid) {
      return jsonResponse({ error: { code: 401, message: "Unauthorized: Invalid or expired Firebase idToken." } });
    }

    var action = postData.action;
    Logger.log("[GAS Proxy] Authenticated doPost. Action: " + action + " | uid: " + uid);

    // ACTION: Lấy thời tiết từ OpenWeather với kiểm tra biên tọa độ
    if (action === "weather") {
      var lat = Number(postData.lat);
      var lon = Number(postData.lon);
      if (!isFinite(lat) || !isFinite(lon) || lat < -90 || lat > 90 || lon < -180 || lon > 180) {
        return jsonResponse({ error: { code: 400, message: "Invalid lat/lon coordinates." } });
      }
      var openWeatherKey = scriptProperties.getProperty("OPENWEATHER_API_KEY");
      if (!openWeatherKey) {
        return jsonResponse({ error: { code: 500, message: "OPENWEATHER_API_KEY missing." } });
      }
      var weatherUrl = "https://api.openweathermap.org/data/2.5/weather?lat=" +
        encodeURIComponent(String(lat)) + "&lon=" + encodeURIComponent(String(lon)) +
        "&appid=" + encodeURIComponent(openWeatherKey) + "&units=metric&lang=vi";
      var weatherResp = UrlFetchApp.fetch(weatherUrl, { muteHttpExceptions: true });
      return jsonResponse(JSON.parse(weatherResp.getContentText()));
    }

    // ACTION: Gửi thông báo feedback Telegram an toàn (HTML-escaped ở server)
    if (action === "telegram_feedback") {
      var feedbackId = escapeHtml(postData.feedbackId || "").substring(0, 128);
      var userName = escapeHtml(postData.userName || "Nông dân").substring(0, 120);
      var roleRaw = String(postData.userRole || "FARMER").toUpperCase();
      var roleLabel = roleRaw === "TRADER" ? "Thương lái" : "Nông dân";
      var messageBody = escapeHtml(postData.message || "").substring(0, 2000);
      if (!feedbackId || !messageBody) {
        return jsonResponse({ error: { code: 400, message: "Missing feedbackId or message." } });
      }
      var formattedMsg =
        "<b>📩 PHẢN HỒI MỚI TỪ APP CÂN LÚA</b>\n" +
        "👤 <b>Người gửi:</b> " + userName + " (" + roleLabel + ")\n" +
        "💬 <b>Nội dung:</b> \"" + messageBody + "\"\n\n" +
        "Ref: <code>" + feedbackId + "</code>\n" +
        "──────────────────\n" +
        "👉 <b>Trả lời:</b> Hãy nhấn giữ tin nhắn này và chọn <b>\"Reply\" (Trả lời)</b> để gửi câu trả lời về App cho user.";
      return jsonResponse(sendTelegramMessage(formattedMsg, true));
    }

    // ACTION: Gửi tin nhắn Telegram thô (plain text để tránh HTML injection)
    if (action === "telegram") {
      var message = postData.message;
      if (!message) {
        return jsonResponse({ error: { code: 400, message: "Thiếu nội dung message." } });
      }
      return jsonResponse(sendTelegramMessage(String(message).substring(0, 3500), false));
    }
    
    // ACTION: Gọi AI qua OpenRouter (Trả về trực tiếp JSON của OpenRouter)
    if (action === 'openrouter') {
      var openRouterKey = scriptProperties.getProperty('OPENROUTER_API_KEY');
      if (!openRouterKey) {
        Logger.log("[GAS Proxy] Error: OPENROUTER_API_KEY is missing in script properties!");
        return jsonResponse({ error: "Chưa cấu hình API Key OpenRouter." });
      }

      // M-17: Chỉ dùng 1 model duy nhất `openrouter/free` (router tự chọn provider còn sống).
      // Nếu model này fail 405/404 trong tương lai, cần đổi sang model khác tại đây.
      var currentModel = postData.model || MODEL;
      Logger.log("[GAS Proxy] Received openrouter request. Model: " + currentModel + " | Messages: " + (postData.messages ? postData.messages.length : 0));

      var openRouterPayload = {
        model: currentModel,
        messages: postData.messages
      };

      var url = "https://openrouter.ai/api/v1/chat/completions";
      var start = new Date().getTime();
      var response;
      try {
        response = UrlFetchApp.fetch(url, {
          method: "POST",
          headers: {
            "Authorization": "Bearer " + openRouterKey,
            "Content-Type": "application/json",
            "HTTP-Referer": "https://github.com/ThinhNguyen2005/appCanLua",
            "X-Title": "App Can Lua"
          },
          payload: JSON.stringify(openRouterPayload),
          muteHttpExceptions: true
        });
      } catch (e) {
        Logger.log("[GAS Proxy] UrlFetch exception: " + e);
        return jsonResponse({
          error: {
            code: -1,
            message: "Không kết nối được OpenRouter: " + e.toString()
          }
        });
      }
      var end = new Date().getTime();
      var code = response.getResponseCode();
      var text = response.getContentText();
      Logger.log("[GAS Proxy] OpenRouter response code: " + code + " | time: " + (end - start) + "ms | bodyLen: " + text.length);

      if (code === 200) {
        // M-18: Tách chỉ phần cần thiết từ OpenRouter trước khi trả cho client.
        // Lý do: body OpenRouter đầy đủ chứa reasoning_details, usage, model, fingerprint...
        // dễ dài 5-15 KB. GAS echo endpoint đôi khi trả 405 khi response body lớn
        // (ghi nhận: AI trả lời dài 500 tokens → body ~12KB, GAS 405 với status thật
        // là 200 từ OpenRouter). Strip xuống còn ~1-2 KB để tránh bug này.
        try {
          var or = JSON.parse(text);
          var content = (or.choices && or.choices[0] && or.choices[0].message)
            ? or.choices[0].message.content
            : "";
          var finishReason = (or.choices && or.choices[0])
            ? (or.choices[0].finish_reason || or.choices[0].native_finish_reason || "stop")
            : "stop";
          return jsonResponse({
            ok: true,
            content: content || "",
            model: or.model || currentModel,
            finishReason: finishReason
          });
        } catch (e) {
          Logger.log("[GAS Proxy] 200 OK but body is not valid JSON: " + text.substring(0, 300));
          return jsonResponse({ error: "OpenRouter trả 200 nhưng body không phải JSON.", raw: text.substring(0, 500) });
        }
      }

      // M-17: Ghi log body lỗi để debug — rất quan trọng vì OpenRouter thường
      // trả 405/404 với error message chi tiết trong body. Trước đây code chỉ
      // log code + length nên không biết lý do thật.
      Logger.log("[GAS Proxy] Non-200 body from OpenRouter: " + text.substring(0, 500));

      var parsed;
      try { parsed = JSON.parse(text); } catch (e) { parsed = { error: { message: text.substring(0, 300) } }; }
      return jsonResponse({
        error: {
          code: code,
          message: "OpenRouter trả " + code + " cho model '" + currentModel + "': " + (parsed.error ? parsed.error.message : "no message"),
          hint: code === 405
            ? "Model 'openrouter/free' có thể tạm thời không route được provider nào. Thử lại sau vài phút."
            : (code === 404 ? "Model không tồn tại trên OpenRouter. Có thể cần đổi sang model khác." : null)
        }
      });
    }
    
    return jsonResponse({ error: "Action POST không được hỗ trợ." });
    
  } catch (error) {
    Logger.log("[GAS Proxy] Error in doPost: " + error.toString());
    return jsonResponse({ error: error.toString() });
  }
}

// ─── HÀM GỬI TELEGRAM DÙNG CHUNG ──────────────────────────────────────────
function sendTelegramMessage(message, useHtml) {
  var scriptProperties = PropertiesService.getScriptProperties();
  var botToken = scriptProperties.getProperty('TELEGRAM_BOT_TOKEN');
  var chatId = scriptProperties.getProperty('TELEGRAM_ADMIN_CHAT_ID');
  
  if (!botToken || !chatId) {
    return { error: "Chưa cấu hình thông tin bot Telegram hoặc Admin Chat ID." };
  }
  
  var url = "https://api.telegram.org/bot" + botToken + "/sendMessage";
  var payload = {
    chat_id: chatId,
    text: message
  };
  if (useHtml) {
    payload.parse_mode = "HTML";
  }
  
  var response = UrlFetchApp.fetch(url, {
    method: "POST",
    contentType: "application/json",
    payload: JSON.stringify(payload),
    muteHttpExceptions: true
  });
  
  var code = response.getResponseCode();
  return { code: code, success: code === 200, response: JSON.parse(response.getContentText()) };
}

// ─── HÀM KIỂM TRA KẾT NỐI OPENROUTER (Chạy thủ công từ Editor để debug) ───────
// Test model `openrouter/free` xem còn hoạt động không.
// Nếu 405/404, cần đổi sang model khác tại biến MODEL.
function testOpenRouter() {
  var scriptProperties = PropertiesService.getScriptProperties();
  var openRouterKey = scriptProperties.getProperty('OPENROUTER_API_KEY');
  var handshakeToken = scriptProperties.getProperty('APP_HANDSHAKE_TOKEN');

  Logger.log("[GAS Test] APP_HANDSHAKE_TOKEN configured: " + (handshakeToken ? "YES (length: " + handshakeToken.length + ")" : "NO"));
  Logger.log("[GAS Test] OPENROUTER_API_KEY configured: " + (openRouterKey ? "YES (length: " + openRouterKey.length + ")" : "NO"));

  if (!openRouterKey) {
    Logger.log("[GAS Test] Lỗi: Chưa cấu hình OPENROUTER_API_KEY trong Script Properties.");
    return;
  }

  var payload = {
    model: MODEL,
    messages: [{ role: "user", content: "Xin chào" }]
  };

  var url = "https://openrouter.ai/api/v1/chat/completions";
  try {
    Logger.log("[GAS Test] Bắt đầu gọi OpenRouter với model: " + MODEL);
    var start = new Date().getTime();
    var response = UrlFetchApp.fetch(url, {
      method: "POST",
      headers: {
        "Authorization": "Bearer " + openRouterKey,
        "Content-Type": "application/json",
        "HTTP-Referer": "https://github.com/ThinhNguyen2005/appCanLua",
        "X-Title": "App Can Lua"
      },
      payload: JSON.stringify(payload),
      muteHttpExceptions: true
    });
    var end = new Date().getTime();

    Logger.log("[GAS Test] Phản hồi từ OpenRouter:");
    Logger.log("- Mã trạng thái (Status Code): " + response.getResponseCode());
    Logger.log("- Thời gian thực thi (Response Time): " + (end - start) + "ms");
    Logger.log("- Nội dung phản hồi (Body): " + response.getContentText());
  } catch (e) {
    Logger.log("[GAS Test] Gặp lỗi ngoại lệ (Exception): " + e.toString());
  }
}
