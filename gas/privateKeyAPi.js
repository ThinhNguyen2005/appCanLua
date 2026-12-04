// Apps Script web app backend for the CanLua Android app.
// Configure all credentials in Project Settings > Script properties.

var DEFAULT_MODEL = "openrouter/free";
var MAX_TELEGRAM_MESSAGE_LENGTH = 3500;

function jsonResponse(data) {
  return ContentService.createTextOutput(JSON.stringify(data))
    .setMimeType(ContentService.MimeType.JSON);
}

function getScriptProperties_() {
  return PropertiesService.getScriptProperties();
}

function escapeHtml(input) {
  return String(input == null ? "" : input)
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&#39;");
}

function escapeHtmlWithinLimit_(input, rawLimit, escapedLimit) {
  var value = String(input == null ? "" : input).trim().substring(0, rawLimit);
  var output = "";
  for (var i = 0; i < value.length; i++) {
    var character = value.charAt(i);
    var escaped = character === "&" ? "&amp;" :
      (character === "<" ? "&lt;" :
        (character === ">" ? "&gt;" :
          (character === "\"" ? "&quot;" :
            (character === "'" ? "&#39;" : character))));
    if (output.length + escaped.length > escapedLimit) break;
    output += escaped;
  }
  return output;
}

function verifyFirebaseIdToken(idToken, props) {
  if (typeof idToken !== "string" || idToken.length < 20) return null;
  var apiKey = props.getProperty("FIREBASE_WEB_API_KEY");
  if (!apiKey) return null;

  try {
    var response = UrlFetchApp.fetch(
      "https://identitytoolkit.googleapis.com/v1/accounts:lookup?key=" + encodeURIComponent(apiKey),
      {
        method: "post",
        contentType: "application/json",
        payload: JSON.stringify({ idToken: idToken }),
        muteHttpExceptions: true
      }
    );
    if (response.getResponseCode() !== 200) return null;
    var data = JSON.parse(response.getContentText());
    var user = data && data.users && data.users[0];
    return user && user.localId ? user.localId : null;
  } catch (ignored) {
    return null;
  }
}

function loadOwnedFeedback_(projectId, feedbackId, idToken, uid) {
  if (!/^[A-Za-z0-9_-]{1,128}$/.test(feedbackId)) return null;
  var url = "https://firestore.googleapis.com/v1/projects/" + encodeURIComponent(projectId) +
    "/databases/(default)/documents/feedbacks/" + encodeURIComponent(feedbackId);
  try {
    var authorization = "Bearer " + idToken;
    if (getScriptProperties_().getProperty("FIRESTORE_USE_SCRIPT_OAUTH") === "true") {
      authorization = "Bearer " + ScriptApp.getOAuthToken();
    }
    var response = UrlFetchApp.fetch(url, {
      method: "get",
      headers: { Authorization: authorization },
      muteHttpExceptions: true
    });
    if (response.getResponseCode() !== 200) return null;

    var document = JSON.parse(response.getContentText());
    var fields = document && document.fields;
    if (!fields || !fields.userId || fields.userId.stringValue !== uid) return null;
    if (!fields.message || typeof fields.message.stringValue !== "string") return null;
    return {
      userName: fields.userName && fields.userName.stringValue ? fields.userName.stringValue : "Nông dân",
      userRole: fields.userRole && fields.userRole.stringValue ? fields.userRole.stringValue : "FARMER",
      message: fields.message.stringValue
    };
  } catch (ignored) {
    return null;
  }
}

function sendTelegramMessage(message, useHtml) {
  var props = getScriptProperties_();
  var token = props.getProperty("TELEGRAM_BOT_TOKEN");
  var chatId = props.getProperty("TELEGRAM_ADMIN_CHAT_ID");
  if (!token || !chatId) return { success: false, code: 500 };

  var payload = { chat_id: chatId, text: useHtml ? String(message) : String(message).substring(0, MAX_TELEGRAM_MESSAGE_LENGTH) };
  if (useHtml) payload.parse_mode = "HTML";
  try {
    var response = UrlFetchApp.fetch("https://api.telegram.org/bot" + token + "/sendMessage", {
      method: "post",
      contentType: "application/json",
      payload: JSON.stringify(payload),
      muteHttpExceptions: true
    });
    return { success: response.getResponseCode() === 200, code: response.getResponseCode() };
  } catch (ignored) {
    return { success: false, code: 502 };
  }
}

function buildFeedbackNotification_(feedbackId, feedback) {
  var role = String(feedback.userRole || "FARMER").toUpperCase() === "TRADER" ? "Thương lái" : "Nông dân";
  var userName = escapeHtml(String(feedback.userName || "Nông dân").trim().substring(0, 120));
  var message = escapeHtmlWithinLimit_(feedback.message, 2000, 3300);
  return "<b>📩 PHẢN HỒI MỚI TỪ APP CÂN LÚA</b>\n" +
    "👤 <b>Người gửi:</b> " + userName + " (" + role + ")\n" +
    "💬 <b>Nội dung:</b> \"" + message + "\"\n\n" +
    "Ref: <code>" + feedbackId + "</code>\n" +
    "──────────────────\n" +
    "👉 <b>Trả lời:</b> Hãy trả lời tin nhắn này trong Telegram để phản hồi người dùng qua ứng dụng.";
}

function doGet() {
  return jsonResponse({ error: "Use POST with Firebase idToken in JSON body." });
}

function doPost(e) {
  var props = getScriptProperties_();
  var apiKey = props.getProperty("FIREBASE_WEB_API_KEY");
  if (!apiKey) return jsonResponse({ error: { code: 503, message: "Server authentication is not configured." } });

  try {
    var body = JSON.parse(e && e.postData && e.postData.contents ? e.postData.contents : "{}");
    var uid = verifyFirebaseIdToken(body.idToken, props);
    if (!uid) return jsonResponse({ error: { code: 401, message: "Unauthorized: Invalid or expired Firebase idToken." } });

    if (body.action === "weather") return getWeather_(body, props);
    if (body.action === "telegram_feedback") return sendFeedbackNotification_(body, props, uid);
    if (body.action === "telegram") return sendGenericTelegramMessage_(body);
    if (body.action === "openrouter") return callOpenRouter_(body, props);
    return jsonResponse({ error: "Action POST không được hỗ trợ." });
  } catch (ignored) {
    return jsonResponse({ error: { code: 400, message: "Invalid request." } });
  }
}

function sendFeedbackNotification_(body, props, uid) {
  var projectId = props.getProperty("PROJECT_ID");
  if (!projectId) return jsonResponse({ error: { code: 503, message: "Server feedback service is not configured." } });
  var feedback = loadOwnedFeedback_(projectId, String(body.feedbackId || ""), String(body.idToken || ""), uid);
  if (!feedback) return jsonResponse({ error: { code: 403, message: "Feedback is unavailable." } });

  var result = sendTelegramMessage(buildFeedbackNotification_(String(body.feedbackId), feedback), true);
  return jsonResponse(result);
}

function sendGenericTelegramMessage_(body) {
  var message = String(body.message || "").trim();
  if (!message) return jsonResponse({ error: { code: 400, message: "Thiếu nội dung message." } });
  // Keep free-form bot messages visually distinct from official feedback notices.
  var result = sendTelegramMessage("ℹ️ Tin nhắn đã gửi bởi người dùng ứng dụng (không phải phản hồi chính thức):\n" + message, false);
  return jsonResponse(result);
}

function getWeather_(body, props) {
  if ((typeof body.lat !== "number" && typeof body.lat !== "string") ||
      (typeof body.lon !== "number" && typeof body.lon !== "string") ||
      String(body.lat).trim() === "" || String(body.lon).trim() === "") {
    return jsonResponse({ error: { code: 400, message: "Invalid lat/lon coordinates." } });
  }
  var lat = Number(body.lat);
  var lon = Number(body.lon);
  if (!isFinite(lat) || !isFinite(lon) || lat < -90 || lat > 90 || lon < -180 || lon > 180) {
    return jsonResponse({ error: { code: 400, message: "Invalid lat/lon coordinates." } });
  }
  var key = props.getProperty("OPENWEATHER_API_KEY");
  if (!key) return jsonResponse({ error: { code: 503, message: "Weather service is not configured." } });
  try {
    var url = "https://api.openweathermap.org/data/2.5/weather?lat=" + encodeURIComponent(String(lat)) +
      "&lon=" + encodeURIComponent(String(lon)) + "&appid=" + encodeURIComponent(key) + "&units=metric&lang=vi";
    var response = UrlFetchApp.fetch(url, { muteHttpExceptions: true });
    var data = JSON.parse(response.getContentText());
    if (response.getResponseCode() < 200 || response.getResponseCode() >= 300) {
      return jsonResponse({ error: { code: response.getResponseCode(), message: "Weather service request failed." } });
    }
    return jsonResponse(data);
  } catch (ignored) {
    return jsonResponse({ error: { code: 502, message: "Weather service unavailable." } });
  }
}

function callOpenRouter_(body, props) {
  var key = props.getProperty("OPENROUTER_API_KEY");
  if (!key) return jsonResponse({ error: "OpenRouter is not configured." });
  if (!Array.isArray(body.messages) || body.messages.length === 0) {
    return jsonResponse({ error: { code: 400, message: "Missing messages." } });
  }

  try {
    var response = UrlFetchApp.fetch("https://openrouter.ai/api/v1/chat/completions", {
      method: "post",
      headers: {
        Authorization: "Bearer " + key,
        "Content-Type": "application/json",
        "HTTP-Referer": "https://github.com/ThinhNguyen2005/appCanLua",
        "X-Title": "App Can Lua"
      },
      payload: JSON.stringify({ model: DEFAULT_MODEL, messages: body.messages }),
      muteHttpExceptions: true
    });
    var status = response.getResponseCode();
    if (status === 429) {
      return jsonResponse({ error: { code: 429, message: "OpenRouter is rate limited. Please try again shortly." } });
    }
    if (status !== 200) {
      return jsonResponse({ error: {
        code: status,
        message: "OpenRouter request failed.",
        hint: status === 405 ? "Model 'openrouter/free' có thể tạm thời không route được provider nào. Thử lại sau vài phút." :
          (status === 404 ? "Model không tồn tại trên OpenRouter. Có thể cần đổi sang model khác." : null)
      } });
    }

    var data = JSON.parse(response.getContentText());
    var choice = data && data.choices && data.choices[0];
    if (!choice || !choice.message || typeof choice.message.content !== "string") {
      return jsonResponse({ error: { code: 502, message: "OpenRouter returned an invalid response." } });
    }
    var content = choice.message.content;
    return jsonResponse({
      ok: true,
      content: content || "",
      model: data.model || DEFAULT_MODEL,
      finishReason: choice ? (choice.finish_reason || choice.native_finish_reason || "stop") : "stop"
    });
  } catch (ignored) {
    return jsonResponse({ error: { code: 502, message: "OpenRouter is unavailable." } });
  }
}
