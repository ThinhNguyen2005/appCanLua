package com.giathinh.canlua.ui.component

val DEFAULT_RICE_VARIETIES: List<String> = listOf(
    "ST25",
    "OM18",
    "Đài Thơm 8",
    "Jasmine 85"
)

data class CreateCardValidationResult(
    val isCounterpartyError: Boolean,
    val isVarietyError: Boolean,
    val isCccdError: Boolean
) {
    val isValid: Boolean
        get() = !isCounterpartyError && !isVarietyError && !isCccdError
}

/**
 * Pure validation rules for the create weighing card form (JVM-testable).
 */
fun validateCreateCardForm(
    counterpartyName: String,
    riceVariety: String,
    cccd: String
): CreateCardValidationResult = CreateCardValidationResult(
    isCounterpartyError = counterpartyName.isBlank(),
    isVarietyError = riceVariety.isBlank(),
    isCccdError = cccd.isNotEmpty() && (cccd.length != CCCD_DIGIT_COUNT || !cccd.all { it.isDigit() })
)

/**
 * Normalizes decimal keyboard input (supporting ',' and '.') and allows at most one decimal dot.
 */
fun sanitizeDecimalInput(input: String, maxLength: Int): String {
    if (maxLength <= 0) return ""
    val out = StringBuilder()
    var hasDot = false
    for (ch in input) {
        val normalized = if (ch == ',') '.' else ch
        when {
            normalized.isDigit() -> out.append(normalized)
            normalized == '.' && !hasDot -> {
                hasDot = true
                out.append(normalized)
            }
        }
        if (out.length >= maxLength) break
    }
    return out.toString()
}

/**
 * Merges DB suggestions with popular regional defaults, preserving order and deduplicating.
 */
fun buildVarietySuggestions(
    dbSuggestions: List<String>,
    defaults: List<String> = DEFAULT_RICE_VARIETIES,
    limit: Int = MAX_VARIETY_SUGGESTIONS
): List<String> = (dbSuggestions + defaults)
    .map { it.trim() }
    .filter { it.isNotEmpty() }
    .distinct()
    .take(limit)

/**
 * Counts how many optional secondary fields are populated for the summary badge.
 */
fun countFilledOptionalFields(
    phone: String,
    cccd: String,
    impurity: String,
    moisture: String,
    recordLocation: Boolean
): Int = listOf(
    phone.isNotBlank(),
    cccd.isNotBlank(),
    impurity.isNotBlank(),
    moisture.isNotBlank(),
    recordLocation
).count { it }

private const val CCCD_DIGIT_COUNT = 12
private const val MAX_VARIETY_SUGGESTIONS = 5
