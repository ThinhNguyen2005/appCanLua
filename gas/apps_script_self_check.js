// Local mock checks for the standalone Apps Script files. No network calls are made.
const assert = require("node:assert/strict");
const fs = require("node:fs");
const vm = require("node:vm");

function loadScript(path, globals) {
  const context = vm.createContext(globals);
  vm.runInContext(fs.readFileSync(path, "utf8"), context, { filename: path });
  return context;
}

function httpResponse(code, body) {
  return {
    getResponseCode: () => code,
    getContentText: () => typeof body === "string" ? body : JSON.stringify(body)
  };
}

function textOutput() {
  return {
    body: "",
    setMimeType() { return this; }
  };
}

function testProxy() {
  const properties = new Map([
    ["FIREBASE_WEB_API_KEY", "mock-firebase-web-key"],
    ["PROJECT_ID", "mock-project"],
    ["OPENROUTER_API_KEY", "mock-openrouter-key"],
    ["TELEGRAM_BOT_TOKEN", "123456:mock-token"],
    ["TELEGRAM_ADMIN_CHAT_ID", "98765"]
  ]);
  let storedOwner = "owner-uid";
  let telegramCalls = 0;
  let firestoreAuthorization = "";
  let openRouterPayload = null;
  let openRouterStatus = 200;
  let openRouterBody = { model: "openrouter/free", choices: [{ message: { content: "ok" }, finish_reason: "stop" }] };
  const context = loadScript("gas/privateKeyAPi.js", {
    PropertiesService: { getScriptProperties: () => ({ getProperty: key => properties.get(key) || null }) },
    ContentService: { MimeType: { JSON: "application/json" }, createTextOutput: body => Object.assign(textOutput(), { body }) },
    ScriptApp: { getOAuthToken: () => "mock-owner-oauth" },
    UrlFetchApp: { fetch(url, options) {
      if (url.indexOf("identitytoolkit.googleapis.com") >= 0) return httpResponse(200, { users: [{ localId: "owner-uid" }] });
      if (url.indexOf("firestore.googleapis.com") >= 0) {
        firestoreAuthorization = options.headers.Authorization;
        return httpResponse(200, { fields: {
          userId: { stringValue: storedOwner },
          userName: { stringValue: "Stored User" },
          userRole: { stringValue: "FARMER" },
          message: { stringValue: "Stored feedback" }
        } });
      }
      if (url.indexOf("api.telegram.org") >= 0) {
        telegramCalls++;
        return httpResponse(200, { ok: true });
      }
      if (url.indexOf("openrouter.ai") >= 0) {
        openRouterPayload = JSON.parse(options.payload);
        return httpResponse(openRouterStatus, openRouterBody);
      }
      throw new Error("Unexpected mocked URL");
    } }
  });

  const post = body => JSON.parse(context.doPost({ postData: { contents: JSON.stringify(body) } }).body);
  const aiResult = post({ action: "openrouter", idToken: "mock-id-token-123456789012345", model: "attacker/model", messages: [{ role: "user", content: "hi" }] });
  assert.equal(aiResult.content, "ok");
  assert.equal(openRouterPayload.model, "openrouter/free", "client model override stays pinned");

  properties.set("FIRESTORE_USE_SCRIPT_OAUTH", "true");
  storedOwner = "another-user";
  const callsBeforeDenied = telegramCalls;
  const denied = post({ action: "telegram_feedback", idToken: "mock-id-token-123456789012345", feedbackId: "feedback_123", message: "spoofed" });
  assert.equal(denied.error.code, 403, "another owner's feedback is denied");
  assert.equal(telegramCalls, callsBeforeDenied, "denied feedback never reaches Telegram");
  assert.equal(firestoreAuthorization, "Bearer mock-owner-oauth", "explicit OAuth read mode is used without fallback");

  storedOwner = "owner-uid";
  const sent = post({ action: "telegram_feedback", idToken: "mock-id-token-123456789012345", feedbackId: "feedback_123", message: "client spoofed" });
  assert.equal(sent.success, true);
  assert.equal(telegramCalls, callsBeforeDenied + 1);

  const invalidCoordinates = post({ action: "weather", idToken: "mock-id-token-123456789012345", lat: true, lon: 0 });
  assert.equal(invalidCoordinates.error.code, 400, "boolean coordinates are rejected");

  openRouterStatus = 429;
  const rateLimited = post({ action: "openrouter", idToken: "mock-id-token-123456789012345", messages: [{ role: "user", content: "hi" }] });
  assert.equal(rateLimited.error.code, 429);
}

function testWebhook() {
  const properties = new Map([
    ["TELEGRAM_BOT_TOKEN", "123456:mock-token"],
    ["TELEGRAM_ADMIN_CHAT_ID", "98765"],
    ["TELEGRAM_ADMIN_USER_ID", "12345"],
    ["TELEGRAM_WEBHOOK_PATH_SECRET", "abcdefghijklmnopqrstuvwxyz123456"],
    ["PROJECT_ID", "mock-project"],
    ["CLIENT_EMAIL", "mock@example.invalid"],
    ["PRIVATE_KEY", "mock-private-key"]
  ]);
  const requests = [];
  const context = loadScript("gas/telegram_webhook.js", {
    PropertiesService: { getScriptProperties: () => ({ getProperty: key => properties.get(key) || null }) },
    HtmlService: { createHtmlOutput: body => ({ body }) },
    Utilities: {
      Charset: { UTF_8: "UTF_8" },
      base64EncodeWebSafe: input => Buffer.from(typeof input === "string" ? input : Buffer.from(input)).toString("base64url"),
      computeRsaSha256Signature: () => Buffer.from([1, 2, 3]),
      newBlob: bytes => ({ getBytes: () => bytes })
    },
    UrlFetchApp: { fetch(url, options) {
      requests.push({ url, options });
      if (url.indexOf("oauth2.googleapis.com") >= 0) return httpResponse(200, { access_token: "mock-access-token" });
      if (url.indexOf("firestore.googleapis.com") >= 0) return httpResponse(200, {});
      if (url.indexOf("api.telegram.org") >= 0) return httpResponse(200, { ok: true });
      throw new Error("Unexpected mocked URL");
    } },
    Logger: { log() {} }
  });

  const wrongPath = JSON.parse(context.doPost({ pathInfo: "wrong-path", postData: { contents: "{}" } }).body);
  assert.equal(wrongPath.status, "unauthorized");
  assert.equal(requests.length, 0, "path denial makes no outbound request");

  const id = "feedback_123";
  const newFooter = "\n──────────────────\n👉 Trả lời: Hãy trả lời tin nhắn này trong Telegram để phản hồi người dùng qua ứng dụng.";
  const newText = "📩 PHẢN HỒI MỚI TỪ APP CÂN LÚA\nRef: " + id + newFooter;
  const idOffset = newText.indexOf("Ref: ") + "Ref: ".length;
  assert.equal(context.extractOfficialFeedbackId_(newText, [{ type: "code", offset: idOffset, length: id.length }]), id);
  assert.equal(context.extractOfficialFeedbackId_(newText, []), null, "Ref needs exact Telegram code entity");

  const oldFooter = "\n──────────────────\n👉 Trả lời: Hãy nhấn giữ tin nhắn này và chọn \"Reply\" (Trả lời) để gửi câu trả lời về App cho user.";
  const oldText = "📩 PHẢN HỒI MỚI TỪ APP CÂN LÚA\nRef: " + id + oldFooter;
  const oldOffset = oldText.indexOf("Ref: ") + "Ref: ".length;
  assert.equal(context.extractOfficialFeedbackId_(oldText, [{ type: "code", offset: oldOffset, length: id.length }]), id, "old official reply footer remains usable");

  const message = {
    message_id: 88,
    chat: { id: 98765 },
    from: { id: 12345 },
    text: "Reply text",
    reply_to_message: {
      message_id: 77,
      chat: { id: 98765 },
      from: { id: 123456, is_bot: true },
      text: newText,
      entities: [{ type: "code", offset: idOffset, length: id.length }]
    }
  };
  const wrongAdminUpdate = JSON.parse(JSON.stringify({ message }));
  wrongAdminUpdate.message.from.id = 99999;
  const requestsBeforeBadAdmin = requests.length;
  const ignoredAdmin = JSON.parse(context.doPost({
    pathInfo: "abcdefghijklmnopqrstuvwxyz123456",
    postData: { contents: JSON.stringify(wrongAdminUpdate) }
  }).body);
  assert.equal(ignoredAdmin.status, "ignored");
  assert.equal(requests.length, requestsBeforeBadAdmin, "non-admin replies make no outbound request");

  const result = JSON.parse(context.doPost({
    pathInfo: "abcdefghijklmnopqrstuvwxyz123456",
    postData: { contents: JSON.stringify({ message }) }
  }).body);
  assert.equal(result.status, "success");
  const patchRequest = requests.find(request => request.url.indexOf("firestore.googleapis.com") >= 0);
  assert.ok(patchRequest.url.includes("currentDocument.exists=true"), "patch requires the feedback document to exist");
  const patchBody = JSON.parse(patchRequest.options.payload);
  assert.deepEqual(Object.keys(patchBody), ["fields"], "PATCH body remains a Firestore Document");
  const telegramRequest = requests.find(request => request.url.indexOf("api.telegram.org") >= 0);
  assert.equal(JSON.parse(telegramRequest.options.payload).reply_parameters.message_id, 88);
}

function testRiceSync() {
  const properties = new Map([
    ["SUPABASE_URL", "https://mock.supabase.invalid"],
    ["SPREADSHEET_ID", "mock-sheet"],
    ["SUPABASE_PUBLISHABLE_KEY", "mock-publishable"],
    ["SUPABASE_GAS_KEY", "mock-gas-key"]
  ]);
  let upsertStatus = 201;
  let lastRequest = null;
  const context = loadScript("gas/supabase_price_sync.js", {
    PropertiesService: { getScriptProperties: () => ({ getProperty: key => properties.get(key) || null }) },
    UrlFetchApp: { fetch(url, options) {
      lastRequest = { url, options };
      return httpResponse(upsertStatus, "");
    } }
  });

  const config = context.getRiceSyncConfig_();
  assert.equal(config.headers.apikey, "mock-publishable");
  assert.equal(config.headers["x-gas-key"], "mock-gas-key");
  assert.equal(config.headers.Authorization, undefined, "publishable mode uses apikey only");

  const row = [new Date(), "ST25", 5000, 5500, "UP", "Nguồn", "ĐBSCL", "lúa khô"];
  const invalid = [new Date(), "OM5451", "5,5", 6000, "UP", "", "ĐBSCL", "lúa khô"];
  const descending = [new Date(), "IR50404", 7000, 6000, "DOWN", "", "ĐBSCL", "lúa khô"];
  const prices = context.makePriceRows_([row, invalid, descending], 123);
  assert.equal(prices.length, 1, "invalid and locale-ambiguous prices are rejected");
  assert.equal(prices[0].id, "st25_bscl");
  assert.equal(prices[0].price_avg7d, 5250);
  assert.throws(() => context.makePriceRows_([row, row], 123), /Duplicate rice price ID/);

  upsertStatus = 403;
  assert.throws(() => context.supabaseUpsert("rice_prices", prices, config), /HTTP 403/);
  assert.equal(lastRequest.options.headers.apikey, "mock-publishable", "HTTP failure does not switch credentials");

  properties.delete("SUPABASE_PUBLISHABLE_KEY");
  properties.set("SUPABASE_ANON_KEY", "mock-legacy-anon");
  const anonConfig = context.getRiceSyncConfig_();
  assert.equal(anonConfig.headers.apikey, "mock-legacy-anon");
  assert.equal(anonConfig.headers.Authorization, "Bearer mock-legacy-anon");
  assert.equal(anonConfig.headers["x-gas-key"], "mock-gas-key");

  properties.delete("SUPABASE_ANON_KEY");
  properties.delete("SUPABASE_GAS_KEY");
  properties.set("SUPABASE_SECRET_KEY", "mock-supabase-secret");
  const secretConfig = context.getRiceSyncConfig_();
  assert.equal(secretConfig.headers.apikey, "mock-supabase-secret");
  assert.equal(secretConfig.headers.Authorization, undefined, "sb_secret is sent through apikey only");

  properties.delete("SUPABASE_SECRET_KEY");
  properties.set("SUPABASE_SERVICE_ROLE_KEY", "mock-legacy-service-role");
  const serviceRoleConfig = context.getRiceSyncConfig_();
  assert.equal(serviceRoleConfig.headers.apikey, "mock-legacy-service-role");
  assert.equal(serviceRoleConfig.headers.Authorization, "Bearer mock-legacy-service-role");

  properties.set("SUPABASE_URL", "http://mock.supabase.invalid");
  assert.throws(() => context.getRiceSyncConfig_(), /HTTPS/);
}

assert.equal(
  fs.readFileSync("gas/telegram_webhook.js", "utf8"),
  fs.readFileSync("tools/telegram_webhook.js", "utf8"),
  "tools/telegram_webhook.js must remain an exact compatibility mirror"
);
testProxy();
testWebhook();
testRiceSync();
process.stdout.write("Apps Script mock self-checks passed.\n");
