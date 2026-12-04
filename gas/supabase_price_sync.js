// Google Sheets -> Supabase rice_prices sync.
// Configure values in Project Settings > Script properties.

var CONFIG = {
  SHEET_NAME: "Hôm Nay",
  DATA_START_ROW: 2,
  TABLE: "rice_prices"
};

var COL = {
  UPDATED_AT: 0,
  VARIETY: 1,
  PRICE_MIN: 2,
  PRICE_MAX: 3,
  TREND: 4,
  SOURCE: 5,
  REGION: 6,
  RICE_TYPE: 7
};

function getRiceSyncConfig_() {
  var props = PropertiesService.getScriptProperties();
  var url = String(props.getProperty("SUPABASE_URL") || "").replace(/\/+$/, "");
  var publishableKey = props.getProperty("SUPABASE_PUBLISHABLE_KEY") || "";
  var secretKey = props.getProperty("SUPABASE_SECRET_KEY") || "";
  var anonKey = props.getProperty("SUPABASE_ANON_KEY") || "";
  var gasKey = props.getProperty("SUPABASE_GAS_KEY") || "";
  var legacyServiceRoleKey = props.getProperty("SUPABASE_SERVICE_ROLE_KEY") || "";
  var spreadsheetId = props.getProperty("SPREADSHEET_ID") || "";
  var sheetName = String(props.getProperty("SHEET_NAME") || CONFIG.SHEET_NAME).trim() || CONFIG.SHEET_NAME;
  if (!/^https:\/\//i.test(url) || !spreadsheetId) throw new Error("SUPABASE_URL must use HTTPS and SPREADSHEET_ID is required.");

  if (publishableKey || (gasKey && !anonKey)) {
    if (!publishableKey || !gasKey) throw new Error("SUPABASE_PUBLISHABLE_KEY and SUPABASE_GAS_KEY must both be configured.");
    return {
      url: url,
      spreadsheetId: spreadsheetId,
      sheetName: sheetName,
      headers: { apikey: publishableKey, "x-gas-key": gasKey }
    };
  }

  if (anonKey || gasKey) {
    if (!anonKey || !gasKey) throw new Error("Legacy SUPABASE_ANON_KEY and SUPABASE_GAS_KEY must both be configured.");
    return {
      url: url,
      spreadsheetId: spreadsheetId,
      sheetName: sheetName,
      headers: { apikey: anonKey, Authorization: "Bearer " + anonKey, "x-gas-key": gasKey }
    };
  }

  if (secretKey) {
    return { url: url, spreadsheetId: spreadsheetId, sheetName: sheetName, headers: { apikey: secretKey } };
  }

  if (!legacyServiceRoleKey) {
    throw new Error("Configure SUPABASE_PUBLISHABLE_KEY + SUPABASE_GAS_KEY, or an explicit SUPABASE_SECRET_KEY/SUPABASE_SERVICE_ROLE_KEY transition.");
  }
  return {
    url: url,
    spreadsheetId: spreadsheetId,
    sheetName: sheetName,
    headers: { apikey: legacyServiceRoleKey, Authorization: "Bearer " + legacyServiceRoleKey }
  };
}

function parsePrice_(value) {
  if (typeof value === "number") return isFinite(value) && value > 0 ? value : null;
  if (typeof value !== "string" || value.trim() === "") return null;
  var parsed = Number(value.trim());
  return isFinite(parsed) && parsed > 0 ? parsed : null;
}

function parseTrend_(value) {
  var raw = String(value || "").trim().toUpperCase();
  if (!raw) return "STABLE";
  if (raw === "UP" || raw.indexOf("TĂNG") !== -1 || /^TANG\b/.test(raw)) return "UP";
  if (raw === "DOWN" || raw.indexOf("GIẢM") !== -1 || /^GIAM\b/.test(raw)) return "DOWN";
  return "STABLE";
}

function parseUpdatedAt_(value, fallbackMs) {
  if (Object.prototype.toString.call(value) === "[object Date]") {
    var ms = value.getTime();
    return isFinite(ms) && ms > 0 ? ms : fallbackMs;
  }
  if (typeof value === "number" && isFinite(value) && value > 1e11) {
    return Math.floor(value);
  }
  if (typeof value === "string") {
    var trimmed = value.trim();
    if (!trimmed) return fallbackMs;
    var vnMatch = trimmed.match(/^(\d{1,2})\/(\d{1,2})\/(\d{4})(?:\s+(\d{1,2}):(\d{2})(?::(\d{2}))?)?$/);
    if (vnMatch) {
      var dd = Number(vnMatch[1]);
      var mm = Number(vnMatch[2]);
      var yyyy = Number(vnMatch[3]);
      var hh = vnMatch[4] ? Number(vnMatch[4]) : 0;
      var mi = vnMatch[5] ? Number(vnMatch[5]) : 0;
      var ss = vnMatch[6] ? Number(vnMatch[6]) : 0;
      if (mm >= 1 && mm <= 12 && dd >= 1 && dd <= 31 && hh <= 23 && mi <= 59 && ss <= 59) {
        var vnDate = Date.UTC(yyyy, mm - 1, dd, hh - 7, mi, ss);
        if (isFinite(vnDate) && vnDate > 0) return vnDate;
      }
    }
    var parsed = Date.parse(trimmed);
    if (isFinite(parsed) && parsed > 0) return parsed;
  }
  return fallbackMs;
}

function makePriceRows_(rows, now) {
  var prices = [];
  var seenIds = Object.create(null);
  rows.forEach(function(row) {
    var variety = String(row[COL.VARIETY] || "").trim();
    if (!variety) return;

    var priceMin = parsePrice_(row[COL.PRICE_MIN]);
    var priceMax = parsePrice_(row[COL.PRICE_MAX]);
    if (priceMin === null || priceMax === null || priceMin > priceMax) return;

    var trend = parseTrend_(row[COL.TREND]);
    var source = String(row[COL.SOURCE] || "").trim();
    var region = String(row[COL.REGION] || "ĐBSCL").trim();
    var riceType = String(row[COL.RICE_TYPE] || "lúa khô").trim();

    // Preserve the deployed deterministic ID and current column contract.
    var id = (variety + "_" + region).toLowerCase().replace(/\s+/g, "_").replace(/[^a-z0-9_]/g, "");
    if (seenIds[id]) throw new Error("Duplicate rice price ID '" + id + "'; keep only one current row per variety and region.");
    seenIds[id] = true;
    prices.push({
      id: id,
      variety: variety,
      price_min: priceMin,
      price_max: priceMax,
      // Existing field is a price midpoint; this does not claim to be a 7-day history.
      price_avg7d: (priceMin + priceMax) / 2,
      region: region,
      updated_at: parseUpdatedAt_(row[COL.UPDATED_AT], now),
      trend: trend,
      rice_type: riceType,
      source: source || "Tổng hợp",
      active: true
    });
  });
  return prices;
}

function syncPricesToSupabase() {
  var lock = LockService.getScriptLock();
  if (!lock.tryLock(30000)) throw new Error("A rice price sync is already running.");
  try {
    var config = getRiceSyncConfig_();
    var sheet = SpreadsheetApp.openById(config.spreadsheetId).getSheetByName(config.sheetName);
    if (!sheet) throw new Error("Sheet '" + config.sheetName + "' was not found.");

    var lastRow = sheet.getLastRow();
    if (lastRow < CONFIG.DATA_START_ROW) {
      Logger.log("No data rows found.");
      return;
    }
    var rows = sheet.getRange(CONFIG.DATA_START_ROW, 1, lastRow - CONFIG.DATA_START_ROW + 1, 8).getValues();
    var prices = makePriceRows_(rows, Date.now());
    if (prices.length === 0) throw new Error("No rows with valid positive rice prices were found.");

    supabaseUpsert(CONFIG.TABLE, prices, config);
    Logger.log("Synced " + prices.length + " rice price rows.");
  } finally {
    lock.releaseLock();
  }
}

function supabaseUpsert(table, rows, config) {
  config = config || getRiceSyncConfig_();
  var response = UrlFetchApp.fetch(config.url + "/rest/v1/" + encodeURIComponent(table), {
    method: "post",
    headers: Object.assign({}, config.headers, {
      "Content-Type": "application/json",
      Prefer: "resolution=merge-duplicates"
    }),
    payload: JSON.stringify(rows),
    muteHttpExceptions: true
  });
  var status = response.getResponseCode();
  if (status < 200 || status >= 300) throw new Error("Supabase upsert failed with HTTP " + status + ".");
  return { status: status };
}

function deactivateVariety(variety, region) {
  var config = getRiceSyncConfig_();
  var id = (variety + "_" + (region || "ĐBSCL")).toLowerCase().replace(/\s+/g, "_").replace(/[^a-z0-9_]/g, "");
  var url = config.url + "/rest/v1/" + CONFIG.TABLE + "?id=eq." + encodeURIComponent(id);
  var response = UrlFetchApp.fetch(url, {
    method: "patch",
    headers: Object.assign({}, config.headers, { "Content-Type": "application/json" }),
    payload: JSON.stringify({ active: false, updated_at: Date.now() }),
    muteHttpExceptions: true
  });
  if (response.getResponseCode() < 200 || response.getResponseCode() >= 300) {
    throw new Error("Supabase deactivation failed with HTTP " + response.getResponseCode() + ".");
  }
}

function listActivePrices() {
  var config = getRiceSyncConfig_();
  var url = config.url + "/rest/v1/" + CONFIG.TABLE +
    "?active=eq.true&order=updated_at.desc&select=variety,price_min,price_max,trend,region";
  var response = UrlFetchApp.fetch(url, { method: "get", headers: config.headers, muteHttpExceptions: true });
  if (response.getResponseCode() < 200 || response.getResponseCode() >= 300) {
    throw new Error("Supabase price read failed with HTTP " + response.getResponseCode() + ".");
  }
  var prices = JSON.parse(response.getContentText());
  Logger.log("Active prices count: " + prices.length);
  prices.forEach(function(price) {
    Logger.log(price.variety + " [" + price.region + "]: " + price.price_min + "-" + price.price_max + " (" + price.trend + ")");
  });
}

function setupTriggers() {
  var config = getRiceSyncConfig_();
  var spreadsheet = SpreadsheetApp.openById(config.spreadsheetId);
  if (!spreadsheet.getSheetByName(config.sheetName)) throw new Error("Sheet '" + config.sheetName + "' was not found.");
  ScriptApp.getProjectTriggers().forEach(function(trigger) {
    if (trigger.getHandlerFunction() === "syncPricesToSupabase") ScriptApp.deleteTrigger(trigger);
  });
  ScriptApp.newTrigger("syncPricesToSupabase").timeBased().everyMinutes(30).create();
  ScriptApp.newTrigger("syncPricesToSupabase")
    .forSpreadsheet(spreadsheet)
    .onEdit()
    .create();
  Logger.log("Rice price sync triggers created: every 30 minutes and on edit.");
}
