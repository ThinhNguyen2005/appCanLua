// Telegram -> Firestore feedback reply webhook.
// Keep this in its own Apps Script project; it has a doPost separate from the proxy.

function webhookJson_(data) {
  return HtmlService.createHtmlOutput(JSON.stringify(data));
}

function webhookConfig_() {
  var props = PropertiesService.getScriptProperties();
  return {
    botToken: props.getProperty("TELEGRAM_BOT_TOKEN") || "",
    adminChatId: props.getProperty("TELEGRAM_ADMIN_CHAT_ID") || "",
    adminUserId: props.getProperty("TELEGRAM_ADMIN_USER_ID") || "",
    pathSecret: props.getProperty("TELEGRAM_WEBHOOK_PATH_SECRET") || "",
    projectId: props.getProperty("PROJECT_ID") || "",
    clientEmail: props.getProperty("CLIENT_EMAIL") || "",
    privateKey: normalizePrivateKey_(props.getProperty("PRIVATE_KEY") || "")
  };
}

function normalizePrivateKey_(privateKey) {
  return String(privateKey).replace(/\\n/g, "\n");
}

function validPathSecret_(secret) {
  return typeof secret === "string" && /^[A-Za-z0-9_-]{32,128}$/.test(secret);
}

function constantTimeEquals_(a, b) {
  if (typeof a !== "string" || typeof b !== "string" || a.length === 0 || a.length !== b.length) {
    return false;
  }
  var diff = 0;
  for (var i = 0; i < a.length; i++) {
    diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  }
  return diff === 0;
}

function doPost(e) {
  var config = webhookConfig_();
  var providedSecret = (e && e.parameter && typeof e.parameter.secret === "string" && e.parameter.secret)
    ? e.parameter.secret
    : ((e && typeof e.pathInfo === "string") ? e.pathInfo : "");
  if (!validPathSecret_(config.pathSecret) || !constantTimeEquals_(providedSecret, config.pathSecret)) {
    return webhookJson_({ status: "unauthorized" });
  }

  var update;
  try {
    update = JSON.parse(e.postData && e.postData.contents ? e.postData.contents : "{}");
  } catch (ignored) {
    return webhookJson_({ status: "invalid" });
  }

  var reply = update && update.message;
  var original = reply && reply.reply_to_message;
  if (!reply || !original) return webhookJson_({ status: "ignored" });

  var expectedAdminId = config.adminUserId || config.adminChatId;
  if (!config.adminChatId || !config.botToken ||
      String(reply.chat && reply.chat.id || "") !== config.adminChatId ||
      String(reply.from && reply.from.id || "") !== expectedAdminId) {
    return webhookJson_({ status: "ignored" });
  }

  var botId = config.botToken.split(":")[0];
  if (!/^\d+$/.test(botId) || !original.from || original.from.is_bot !== true ||
      String(original.from.id) !== botId ||
      String(original.chat && original.chat.id || "") !== config.adminChatId) {
    return webhookJson_({ status: "ignored" });
  }

  var replyText = String(reply.text || "").trim().substring(0, 4000);
  if (!replyText) return webhookJson_({ status: "ignored_empty" });

  var feedbackId = extractOfficialFeedbackId_(String(original.text || ""), original.entities || []);
  if (!feedbackId) {
    sendTelegramReply_(config, reply.message_id, "⚠️ Chỉ có thể trả lời tin nhắn phản hồi chính thức từ ứng dụng.");
    return webhookJson_({ status: "ignored_unrecognized_message" });
  }

  var updated = updateFirestoreFeedback_(config, feedbackId, replyText, Date.now());
  sendTelegramReply_(config, reply.message_id, updated
    ? "✅ Đã gửi phản hồi thành công tới người dùng."
    : "❌ Không thể cập nhật phản hồi. Kiểm tra quyền và cấu hình dịch vụ.");
  return webhookJson_({ status: updated ? "success" : "failed" });
}

function extractOfficialFeedbackId_(text, entities) {
  var heading = "📩 PHẢN HỒI MỚI TỪ APP CÂN LÚA";
  var footers = [
    "\n──────────────────\n👉 Trả lời: Hãy trả lời tin nhắn này trong Telegram để phản hồi người dùng qua ứng dụng.",
    "\n──────────────────\n👉 Trả lời: Hãy nhấn giữ tin nhắn này và chọn \"Reply\" (Trả lời) để gửi câu trả lời về App cho user."
  ];
  var footer = null;
  for (var i = 0; i < footers.length; i++) {
    if (text.endsWith(footers[i])) {
      footer = footers[i];
      break;
    }
  }
  if (text.indexOf(heading) !== 0 || !footer) return null;
  var footerStart = text.length - footer.length;
  var refLineStart = text.lastIndexOf("\nRef: ", footerStart);
  if (refLineStart < 0) return null;
  var refLine = text.substring(refLineStart + 1, footerStart);
  var match = refLine.match(/^Ref: ([A-Za-z0-9_-]{1,128})$/);
  if (!match) return null;
  var idOffset = refLineStart + 1 + "Ref: ".length;
  var hasExactCodeEntity = entities.some(function(entity) {
    return entity && entity.type === "code" && entity.offset === idOffset && entity.length === match[1].length;
  });
  return hasExactCodeEntity ? match[1] : null;
}

function sendTelegramReply_(config, replyToMessageId, text) {
  var payload = {
    chat_id: config.adminChatId,
    text: text,
    reply_parameters: { message_id: replyToMessageId }
  };
  try {
    UrlFetchApp.fetch("https://api.telegram.org/bot" + config.botToken + "/sendMessage", {
      method: "post",
      contentType: "application/json",
      payload: JSON.stringify(payload),
      muteHttpExceptions: true
    });
  } catch (ignored) {
    // Do not log exceptions: Apps Script errors can include request URLs.
  }
}

function updateFirestoreFeedback_(config, feedbackId, replyText, replyTimestamp) {
  var accessToken = getGcpAccessToken_(config);
  if (!accessToken) return false;

  var url = "https://firestore.googleapis.com/v1/projects/" + encodeURIComponent(config.projectId) +
    "/databases/(default)/documents/feedbacks/" + encodeURIComponent(feedbackId) +
    "?updateMask.fieldPaths=replyText&updateMask.fieldPaths=replyTimestamp&updateMask.fieldPaths=isReadByUser&currentDocument.exists=true";
  var payload = {
    fields: {
      replyText: { stringValue: replyText },
      replyTimestamp: { integerValue: String(replyTimestamp) },
      isReadByUser: { booleanValue: false }
    }
  };

  try {
    var response = UrlFetchApp.fetch(url, {
      method: "patch",
      contentType: "application/json",
      headers: { Authorization: "Bearer " + accessToken },
      payload: JSON.stringify(payload),
      muteHttpExceptions: true
    });
    var status = response.getResponseCode();
    return status >= 200 && status < 300;
  } catch (ignored) {
    return false;
  }
}

function getGcpAccessToken_(config) {
  if (!config.projectId || !config.clientEmail || !config.privateKey) return null;
  try {
    var now = Math.floor(Date.now() / 1000);
    var jwtHeader = base64EncodeSafe_(JSON.stringify({ alg: "RS256", typ: "JWT" }));
    var jwtClaim = base64EncodeSafe_(JSON.stringify({
      iss: config.clientEmail,
      scope: "https://www.googleapis.com/auth/datastore",
      aud: "https://oauth2.googleapis.com/token",
      exp: now + 3600,
      iat: now
    }));
    var input = jwtHeader + "." + jwtClaim;
    var signature = Utilities.computeRsaSha256Signature(input, config.privateKey);
    var assertion = input + "." + base64EncodeSafe_(Utilities.newBlob(signature).getBytes());
    var response = UrlFetchApp.fetch("https://oauth2.googleapis.com/token", {
      method: "post",
      payload: {
        grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
        assertion: assertion
      },
      muteHttpExceptions: true
    });
    if (response.getResponseCode() !== 200) return null;
    var data = JSON.parse(response.getContentText());
    return data && data.access_token ? data.access_token : null;
  } catch (ignored) {
    return null;
  }
}

function base64EncodeSafe_(input) {
  var encoded = typeof input === "string"
    ? Utilities.base64EncodeWebSafe(input, Utilities.Charset.UTF_8)
    : Utilities.base64EncodeWebSafe(input);
  return encoded.replace(/=+$/, "");
}

// Run once from the Apps Script editor after deploying as a web app.
// Registers ?secret=<path-secret> because Google Apps Script ESF rejects /exec/<pathInfo> with HTTP 401.
function setTelegramWebhook() {
  var config = webhookConfig_();
  var webAppUrl = ScriptApp.getService().getUrl();
  if (!config.botToken || !validPathSecret_(config.pathSecret) || !webAppUrl || !/\/exec\/?$/.test(webAppUrl)) {
    Logger.log("Webhook setup skipped: required settings or a deployed web app are missing.");
    return;
  }
  var webhookUrl = webAppUrl.replace(/\/$/, "") + "?secret=" + encodeURIComponent(config.pathSecret);
  try {
    var response = UrlFetchApp.fetch("https://api.telegram.org/bot" + config.botToken + "/setWebhook", {
      method: "post",
      payload: { url: webhookUrl },
      muteHttpExceptions: true
    });
    var data = JSON.parse(response.getContentText());
    Logger.log("Telegram webhook registration succeeded: " + (response.getResponseCode() === 200 && data.ok === true));
  } catch (ignored) {
    Logger.log("Telegram webhook registration failed. Check settings without printing the webhook URL.");
  }
}
