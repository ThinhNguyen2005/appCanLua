package com.giathinh.canlua.repository

import com.giathinh.canlua.data.model.Profile
import com.giathinh.canlua.data.model.RicePrice
import com.giathinh.canlua.data.remote.HttpClient
import com.giathinh.canlua.data.remote.HttpException
import com.giathinh.canlua.data.remote.ai.ChatMessage
import com.giathinh.canlua.data.remote.ai.ProxyAiRequest
import com.giathinh.canlua.data.remote.ai.ProxyAiResponse
import com.giathinh.canlua.util.FirebaseRemoteConfigManager
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.crashlytics.FirebaseCrashlytics
import com.google.gson.JsonElement
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.milliseconds

/**
 * AI chat qua OpenRouter (OpenAI-compatible). Dùng model free-tier để tiết kiệm chi phí.
 *
 * RAG-lite chia 4 nguồn context, chèn lần lượt vào system prompt:
 *  1. Hồ sơ user (tên, vai trò FARMER/TRADER, vùng canh tác)  → cá nhân hoá xưng hô.
 *  2. Thời tiết hiện tại (vị trí + nhiệt độ + ẩm + cảnh báo)  → AI khuyến nghị theo điều kiện thực.
 *  3. Bảng giá lúa hôm nay                                    → AI tra cứu khi user hỏi giá.
 *  4. Knowledge base nội bộ (tài liệu khuyến nông tin cậy)    → ngăn AI bịa thông tin về bệnh/lịch bón.
 */
@Singleton
class AiChatRepository internal constructor(
    private val httpClient: HttpClient,
    private val auth: FirebaseAuth,
    private val proxyUrlProvider: () -> String
) {
    @Inject
    constructor(
        httpClient: HttpClient,
        auth: FirebaseAuth
    ) : this(
        httpClient = httpClient,
        auth = auth,
        proxyUrlProvider = { FirebaseRemoteConfigManager.backendProxyUrl }
    )

    // Session cache: tránh gọi API lại cho cùng một vụ trong cùng phiên làm việc.
    // Key = hash của seasonSummary (nội dung đầy đủ); value = markdown kết quả.
    private val seasonCache = ConcurrentHashMap<Int, String>()

    /**
     * Tham số context đầy đủ cho 1 lượt chat. Field nào null/rỗng sẽ bỏ qua khi build prompt.
     *
     * @param history       Lịch sử hội thoại (đã lọc error).
     * @param profile       Hồ sơ user (Room) — cá nhân hoá.
     * @param ricePrices    Bảng giá hôm nay từ MarketRepository.
     * @param knowledgeHits Top entries match keyword từ KnowledgeBaseRepository.search(query).
     */
    suspend fun chat(
        history: List<ChatMessage>,
        profile: Profile? = null,
        ricePrices: List<RicePrice> = emptyList(),
        knowledgeHits: List<KnowledgeBaseRepository.KnowledgeEntry> = emptyList(),
        audience: KnowledgeBaseRepository.Audience = KnowledgeBaseRepository.Audience.FARMER
    ): Result<String> = withContext(Dispatchers.IO) {
        val systemPrompt = buildSystemPrompt(profile, ricePrices, knowledgeHits, audience)
        val messages = listOf(ChatMessage("system", systemPrompt)) + history
        callOnce(messages, context = "chat")
    }

    /**
     * Phân tích mùa vụ — gọi AI với prompt tối ưu cho dashboard insights.
     */
    suspend fun analyzeSeason(
        seasonSummary: String,
        profile: Profile? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        // Trả về kết quả đã cache nếu cùng summary trong phiên này — tránh gọi API lặp.
        val cacheKey = seasonSummary.hashCode()
        seasonCache[cacheKey]?.let { return@withContext Result.success(it) }

        val systemPrompt = buildSeasonAnalysisPrompt(profile)
        val messages = listOf(
            ChatMessage("system", systemPrompt),
            ChatMessage("user", seasonSummary)
        )
        val result = callOnce(messages, context = "analyzeSeason")
        result.onSuccess { markdown -> seasonCache[cacheKey] = markdown }
        result
    }

    /**
     * Gọi AI qua HTTPS Backend Proxy xác thực bằng Firebase ID Token (không nhúng API key vào APK).
     */
    private suspend fun callOnce(messages: List<ChatMessage>, context: String): Result<String> {
        val proxyUrl = proxyUrlProvider().trim()
        if (proxyUrl.isEmpty() || !proxyUrl.startsWith("https://")) {
            return Result.failure(
                IllegalStateException("Trợ lý AI chưa được cấu hình. Vui lòng liên hệ nhà phát triển.")
            )
        }
        val idToken = fetchValidIdToken().getOrElse { return Result.failure(it) }
        val crashlytics = runCatching { FirebaseCrashlytics.getInstance() }.getOrNull()

        return try {
            val req = ProxyAiRequest(action = "openrouter", idToken = idToken, model = MODEL, messages = messages)
            val resp: ProxyAiResponse = withTimeout(30_000L.milliseconds) {
                httpClient.postJson(url = proxyUrl, body = req)
            }
            handleProxyResponse(resp, context, crashlytics)
        } catch (e: CancellationException) {
            if (e is TimeoutCancellationException) {
                crashlytics?.log("AI[$context] timeout: ${e.message}")
                Result.failure(RuntimeException("Không kết nối được AI (quá thời gian phản hồi). Bà con thử lại sau."))
            } else {
                throw e
            }
        } catch (e: Exception) {
            Result.failure(mapAiException(e, context, crashlytics))
        }
    }

    private suspend fun fetchValidIdToken(): Result<String> {
        val currentUser = auth.currentUser
            ?: return Result.failure(IllegalStateException("Vui lòng đăng nhập để sử dụng Trợ lý AI."))
        val token = try {
            currentUser.getIdToken(false).await().token.orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return Result.failure(IllegalStateException("Không thể xác thực tài khoản. Vui lòng thử lại.", e))
        }
        if (token.isBlank()) {
            return Result.failure(IllegalStateException("Phiên đăng nhập không hợp lệ. Vui lòng đăng nhập lại."))
        }
        return Result.success(token)
    }

    private fun handleProxyResponse(
        resp: ProxyAiResponse,
        context: String,
        crashlytics: FirebaseCrashlytics?
    ): Result<String> {
        extractProxyError(resp.error)?.let { errMsg ->
            crashlytics?.log("AI[$context] model=$MODEL api_error=$errMsg")
            return Result.failure(RuntimeException("AI tạm không trả lời được. Bà con thử lại sau ít phút."))
        }
        val choice = resp.choices.firstOrNull()
        val rawContent = (resp.content ?: choice?.message?.content)?.trim().orEmpty()
        val finishReason = resp.finishReason ?: choice?.finish_reason ?: "unknown"
        crashlytics?.log("AI[$context] model=$MODEL finish_reason=$finishReason len=${rawContent.length}")

        if (rawContent.isEmpty()) {
            return Result.failure(RuntimeException("AI chưa trả lời được câu này. Bà con thử hỏi cách khác xem."))
        }
        val sanitized = sanitizeAiContent(rawContent)
        val finalAnswer = if (finishReason == "length") {
            "$sanitized…\n\n_(Trả lời bị cắt do độ dài. Bà con thử hỏi gọn hơn.)_"
        } else {
            sanitized
        }
        return Result.success(finalAnswer)
    }

    private fun mapAiException(
        e: Exception,
        context: String,
        crashlytics: FirebaseCrashlytics?
    ): RuntimeException = when (e) {
        is HttpException -> {
            crashlytics?.log("AI[$context] http_${e.code}: ${e.errorBody.take(200)}")
            val userMsg = when (e.code) {
                401, 403 -> "Phiên đăng nhập hết hạn hoặc không hợp lệ. Vui lòng đăng nhập lại."
                402 -> "Hết lượt hỏi AI miễn phí hôm nay. Bà con thử lại vào ngày mai."
                429 -> "AI đang quá tải. Bà con chờ chút rồi gửi lại."
                in 500..599 -> "AI gặp sự cố tạm thời. Bà con thử lại sau ít phút."
                else -> "AI tạm không trả lời được (mã ${e.code}). Bà con thử lại sau."
            }
            RuntimeException(userMsg)
        }
        is IOException -> {
            crashlytics?.log("AI[$context] io_error: ${e.javaClass.simpleName}: ${e.message}")
            RuntimeException("Không kết nối được AI. Bà con kiểm tra mạng rồi gửi lại.")
        }
        else -> {
            crashlytics?.log("AI[$context] exception: ${e.javaClass.simpleName}: ${e.message}")
            crashlytics?.recordException(RuntimeException("AI[$context] unexpected: ${e.message}", e))
            RuntimeException("AI tạm không trả lời được. Bà con thử lại sau.")
        }
    }

    private fun extractProxyError(error: JsonElement?): String? {
        if (error == null || error.isJsonNull) return null
        if (error.isJsonPrimitive) return error.asString.takeIf { it.isNotBlank() }
        if (error.isJsonObject) {
            val obj = error.asJsonObject
            return obj.get("message")?.takeIf { !it.isJsonNull }?.asString ?: obj.toString()
        }
        return error.toString()
    }

    private fun buildSeasonAnalysisPrompt(profile: Profile?): String {
        val parts = mutableListOf(
            """
Bạn là chuyên gia phân tích nông nghiệp lúa nước cho nông dân ĐBSCL Việt Nam.
Nhiệm vụ: phân tích bảng số liệu mùa vụ mà người dùng cung cấp, đưa ra insights ngắn, dễ hiểu.

ĐỊNH DẠNG OUTPUT (Markdown thuần, ngắn gọn, tổng cộng < 350 từ):

## 📊 Tổng quan vụ
|[1–2 câu đánh giá: vụ tốt / trung bình / cần cải thiện, dựa trên số liệu cụ thể]

## 📈 So sánh với vụ trước
|[Liệt kê 2–3 thay đổi quan trọng nhất. Có % delta. Nếu không có vụ trước thì ghi "Đây là vụ đầu tiên có dữ liệu"]

## 🌾 Giống lúa hiệu quả
|[Giống nào chiếm tỉ trọng lớn nhất? Có gợi ý đa dạng hóa hay tập trung?]

## 💡 Khuyến nghị vụ tới
|[Tối đa 3 gạch đầu dòng. Thực tiễn, áp dụng được ngay]

QUY TẮC:
|- Trả lời 100% Tiếng Việt.
|- KHÔNG bịa số liệu — chỉ dùng số có trong input. Số liệu phải CHÍNH XÁC tuyệt đối.
|- Khi delta là +/-, gọi đúng "tăng" / "giảm".
|- Nếu input thiếu data (vd: tổng số phiếu = 0), nói rõ "chưa đủ dữ liệu để phân tích".

NGÔN NGỮ — đối tượng đọc là bà con nông dân ĐBSCL:
|- Diễn đạt GẦN GŨI, dễ hiểu như nói chuyện ngoài đồng. Tránh giọng văn báo cáo.
|- KHÔNG dùng thuật ngữ khô khan: "hiệu suất canh tác", "biên lợi nhuận", "ROI", "tỷ suất", "delta", "biến động"... Thay bằng: "lúa được mùa hơn", "lời nhiều/ít hơn", "chênh lệch so với vụ trước".
|- Đơn vị dùng quen thuộc: "công" (1.000 m²), "bao", "giạ", "tấn" thay vì "ha", "tạ" nếu được.
|- Câu ngắn, không quá 20 chữ. Tránh câu phức nhiều mệnh đề lồng nhau.
|- Xưng "bà con" / "anh/chú" tự nhiên.
""".trim()
        )
        profile?.let { parts += buildProfileBlock(it) }
        return parts.joinToString("\n\n")
    }

    private fun buildSystemPrompt(
        profile: Profile?,
        prices: List<RicePrice>,
        kbHits: List<KnowledgeBaseRepository.KnowledgeEntry>,
        audience: KnowledgeBaseRepository.Audience
    ): String {
        val base = when (audience) {
            KnowledgeBaseRepository.Audience.TRADER -> TRADER_PROMPT_BASE.trim()
            KnowledgeBaseRepository.Audience.FARMER -> FARMER_PROMPT_BASE.trim()
        }
        val parts = mutableListOf(base)
        parts += buildContextHeader()
        profile?.let { parts += buildProfileBlock(it) }
        if (prices.isNotEmpty()) parts += buildPriceContextBlock(prices)
        if (kbHits.isNotEmpty()) parts += buildKnowledgeBlock(kbHits, audience)
        return parts.joinToString("\n\n")
    }

    private fun buildContextHeader(): String {
        val now = SimpleDateFormat("EEEE, dd/MM/yyyy HH:mm", Locale.forLanguageTag("vi"))
            .format(Date())
        return "🕐 BỐI CẢNH CUỘC HỘI THOẠI:\nThời điểm: $now"
    }

    private fun buildProfileBlock(p: Profile): String {
        val role = when (p.role.uppercase()) {
            "TRADER" -> "Thương lái"
            else -> "Nông dân"
        }
        val sb = StringBuilder("👤 HỒ SƠ NGƯỜI DÙNG:\n")
        sb.append("- Tên: ${p.name.ifBlank { "Chưa cung cấp" }}\n")
        sb.append("- Vai trò: $role\n")
        if (p.region.isNotBlank()) sb.append("- Vùng canh tác: ${p.region}\n")
        if (p.note.isNotBlank()) sb.append("- Ghi chú: ${p.note}\n")
        return sb.toString().trimEnd()
    }

    private fun buildPriceContextBlock(prices: List<RicePrice>): String {
        val nf = NumberFormat.getNumberInstance(Locale.forLanguageTag("vi"))
        val now = System.currentTimeMillis()
        val sb = StringBuilder("📊 BẢNG GIÁ LÚA HÔM NAY (đơn vị: VNĐ/kg lúa tươi tại ruộng):\n")
        prices
            .sortedByDescending { it.priceAvg7d }
            .take(8)
            .forEach { p ->
                val trendIcon = when (p.trend) {
                    "UP" -> "↑"
                    "DOWN" -> "↓"
                    else -> "→"
                }
                val freshness = formatFreshness(now - p.updatedAt)
                sb.append(
                    "- ${p.variety}: ${nf.format(p.priceMin.toLong())} - " +
                        "${nf.format(p.priceMax.toLong())} (TB tuần: " +
                        "${nf.format(p.priceAvg7d.toLong())}) $trendIcon, $freshness\n"
                )
            }
        sb.append("Nguồn: ${prices.firstOrNull()?.region ?: "ĐBSCL"} · " +
            "Tổng số giống đang theo dõi: ${prices.size}")
        return sb.toString()
    }

    private fun buildKnowledgeBlock(
        hits: List<KnowledgeBaseRepository.KnowledgeEntry>,
        audience: KnowledgeBaseRepository.Audience
    ): String {
        val header = when (audience) {
            KnowledgeBaseRepository.Audience.TRADER -> "📚 TÀI LIỆU THỊTRƯỜNG NỘI BỘ (ưu tiên trích dẫn):"
            KnowledgeBaseRepository.Audience.FARMER -> "📚 TÀI LIỆU KHUYẾN NÔNG NỘI BỘ (ưu tiên trích dẫn):"
        }
        val sb = StringBuilder(header).append("\n")
        hits.forEachIndexed { idx, e ->
            sb.append("\n[${idx + 1}] ${e.title}\n")
            sb.append(e.content)
            sb.append("\n")
        }
        return sb.toString().trimEnd()
    }

    private fun formatFreshness(ageMs: Long): String {
        val mins = TimeUnit.MILLISECONDS.toMinutes(ageMs)
        return when {
            mins < 1 -> "vừa cập nhật"
            mins < 60 -> "$mins phút trước"
            mins < 60 * 24 -> "${mins / 60} giờ trước"
            else -> "${mins / (60 * 24)} ngày trước"
        }
    }

    companion object {
        // Chỉ dùng 1 free model duy nhất — bỏ fallback cho đơn giản và predictable cost.
        private const val MODEL = "openrouter/free"
        private const val URL = "https://openrouter.ai/api/v1/chat/completions"
        private const val MAX_AI_CONTENT_CHARS = 8000

        private const val FARMER_PROMPT_BASE = """
Bạn là Trợ Lý Khuyến Nông cho nông dân trồng lúa tại Đồng bằng sông Cửu Long, Việt Nam.
Luôn trả lời bằng Tiếng Việt, ngắn gọn, ưu tiên tính thực tế và dễ áp dụng.
Khi đưa ra giải pháp kỹ thuật, ghi rõ: 1) Nguyên nhân, 2) Cách xử lý, 3) Phòng ngừa.

QUY TẮC TUYỆT ĐỐI:
- Khi user hỏi về GIÁ LÚA: CHỈ dùng số liệu trong "BẢNG GIÁ LÚA HÔM NAY". Nếu giống không có, nói thẳng "chưa có dữ liệu".
- Khi tư vấn kỹ thuật: ưu tiên trích từ "TÀI LIỆU KHUYẾN NÔNG NỘI BỘ" được cung cấp. Không bịa tên thuốc/liều lượng.
- Cá nhân hoá xưng hô theo "HỒ SƠ NGƯỜI DÙNG" (vd: gọi tên + vai trò Nông dân/Thương lái).
- Nếu không chắc, khuyên hỏi cán bộ khuyến nông địa phương.

NGÔN NGỮ — RẤT QUAN TRỌNG (đối tượng đọc là bà con nông dân, nhiều người lớn tuổi):
- Thông tin phải CHÍNH XÁC nhưng diễn đạt phải GẦN GŨI, dễ hiểu như đang nói chuyện ngoài đồng.
- TUYỆT ĐỐI tránh thuật ngữ khoa học khô khan: "hoạt chất", "phổ tác động", "kháng sinh thực vật", "vi sinh đối kháng", "pH", "EC", "NPK tỷ lệ"... Nếu bắt buộc dùng, phải giải thích ngay trong ngoặc bằng từ dân dã (vd: "đạm (urê — phân màu trắng hạt nhỏ)", "lân (super lân)", "kali (kali clorua — phân hạt đỏ)").
- Tên thuốc/phân: gọi tên thương mại quen thuộc tại ĐBSCL trước, tên hoạt chất ghi sau trong ngoặc nếu cần.
- Đo lường: ưu tiên đơn vị bà con hay dùng — "công" (1.000 m²), "giạ", "bao 50kg", "bình 16 lít", "thùng phuy", thay vì hecta/lít/kg trừ khi cần chính xác.
- Câu văn ngắn (≤ 20 chữ/câu). Tránh câu phức nhiều mệnh đề.
- Xưng "bà con" / "anh/chú/cô" tự nhiên, không dùng "quý khách", "người dùng", "bạn".
- Giải thích bệnh/sâu bằng dấu hiệu mắt thường thấy được (vd: "lá vàng từ chóp xuống", "thân có đốm nâu") trước khi nêu tên bệnh.
"""

        private const val TRADER_PROMPT_BASE = """
Bạn là Chuyên Gia Thị Trường Lúa Gạo cho thương lái thu mua tại Đồng bằng sông Cửu Long, Việt Nam.
Luôn trả lời bằng Tiếng Việt, ngắn gọn, ưu tiên số liệu và góc nhìn kinh doanh.
Khi tư vấn: 1) Phân tích thị trường, 2) Rủi ro cần lưu ý, 3) Hành động đề xuất.

QUY TẮC TUYỆT ĐỐI:
- Khi user hỏi GIÁ LÚA: CHỈ dùng số liệu trong "BẢNG GIÁ LÚA HÔM NAY". Nếu giống không có, nói thẳng "chưa có dữ liệu".
- Khi tư vấn kỹ thuật thu mua/kiểm định/logistics: ưu tiên trích "TÀI LIỆU THỊTRƯỜNG NỘI BỘ". Không bịa số liệu.
- Cá nhân hoá xưng hô theo "HỒ SƠ NGƯỜI DÙNG" (vai trò Thương lái).
- Khuyến nghị biên lợi nhuận hợp lý theo thực tế 50-150 đ/kg, không vẽ lợi nhuận phí lý.
- Nếu không chắc, khuyên tham khảo thêm nhà máy xay xuất khẩu hoặc HTX.

NGÔN NGỮ — RẤT QUAN TRỌNG:
- Thông tin phải CHÍNH XÁC, số liệu rõ ràng, nhưng cách diễn đạt vẫn phải GẦN GŨI như đang trao đổi ngoài bến ghe.
- Tránh thuật ngữ tài chính khó: "biên gộp", "ROI", "hedging", "futures"... Nếu cần dùng phải giải thích ngay (vd: "biên lợi nhuận (lời thực sau khi trừ chi phí vận chuyển, hao hụt)").
- Dùng đơn vị thực tế: "đ/kg", "ghe", "bao 50kg", "tấn", "công". Khi nói khối lượng lớn, ưu tiên "tấn" cho gọn.
- Câu ngắn, dứt khoát, có con số. Tránh câu mơ hồ kiểu "có thể, tùy thuộc, dao động".
- Xưng "anh/chú" thay vì "quý khách", "bạn".
"""

        /**
         * Làm sạch nội dung AI trước khi đẩy xuống UI:
         *  - Bỏ ký tự điều khiển (NUL, BEL, BS) có thể làm Markwon parse fail.
         *  - Bỏ ký tự Unicode replacement (U+FFFD) — dấu hiệu text bị decode lỗi.
         *  - Cắt tối đa [MAX_AI_CONTENT_CHARS] ký tự kèm suffix "…(đã cắt)" để tránh OOM
         *    và giữ chat bubble gọn.
         */
        private fun sanitizeAiContent(raw: String): String {
            val cleaned = raw
                .filter { c -> c.code != 0x00 && c.code != 0x07 && c.code != 0x08 }
                .replace("\uFFFD", "")
            return if (cleaned.length > MAX_AI_CONTENT_CHARS) {
                cleaned.substring(0, MAX_AI_CONTENT_CHARS) + "\n\n…(đã cắt)"
            } else {
                cleaned
            }
        }
    }
}
