package com.giathinh.canlua.ui.component

import com.giathinh.canlua.data.model.SeasonType
import com.giathinh.canlua.util.SeasonUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class CreateCardFormLogicTest {

    @Test
    fun `validateCreateCardForm requires name, variety, and valid optional 12-digit CCCD`() {
        val emptyResult = validateCreateCardForm(
            counterpartyName = " ",
            riceVariety = "",
            cccd = ""
        )
        assertTrue(emptyResult.isCounterpartyError)
        assertTrue(emptyResult.isVarietyError)
        assertFalse(emptyResult.isCccdError)
        assertFalse(emptyResult.isValid)

        val badCccd = validateCreateCardForm(
            counterpartyName = "Anh Tư",
            riceVariety = "OM18",
            cccd = "089123456"
        )
        assertFalse(badCccd.isCounterpartyError)
        assertFalse(badCccd.isVarietyError)
        assertTrue(badCccd.isCccdError)
        assertFalse(badCccd.isValid)

        val valid = validateCreateCardForm(
            counterpartyName = "Anh Tư",
            riceVariety = "OM18",
            cccd = "089098001234"
        )
        assertTrue(valid.isValid)
    }

    @Test
    fun `sanitizeDecimalInput converts commas and keeps single decimal separator`() {
        assertEquals("18.5", sanitizeDecimalInput("18,5", maxLength = 4))
        assertEquals("5.25", sanitizeDecimalInput("5.2.5kg", maxLength = 5))
        assertEquals("1234", sanitizeDecimalInput("123456", maxLength = 4))
    }

    @Test
    fun `buildVarietySuggestions prioritizes DB items and caps deduplicated list`() {
        val result = buildVarietySuggestions(
            dbSuggestions = listOf(" OM18 ", "Nàng Hoa 9", "", "ST25"),
            limit = 5
        )
        assertEquals(
            listOf("OM18", "Nàng Hoa 9", "ST25", "Đài Thơm 8", "Jasmine 85"),
            result
        )
    }

    @Test
    fun `countFilledOptionalFields counts non-blank secondary fields and gps toggle`() {
        assertEquals(0, countFilledOptionalFields("", "", "", "", false))
        assertEquals(3, countFilledOptionalFields("0901234567", "", "5.0", "", true))
    }

    @Test
    fun `defaultSeasonOption maps Mekong Delta crop calendar months accurately`() {
        val may = Calendar.getInstance().apply { set(2026, Calendar.MAY, 15) }.time
        val sep = Calendar.getInstance().apply { set(2026, Calendar.SEPTEMBER, 10) }.time
        val nov = Calendar.getInstance().apply { set(2026, Calendar.NOVEMBER, 20) }.time
        val feb = Calendar.getInstance().apply { set(2026, Calendar.FEBRUARY, 5) }.time

        val mayOpt = SeasonUtil.defaultSeasonOption(may)
        assertEquals(SeasonType.HE_THU, mayOpt.type)
        assertEquals(2026, mayOpt.year)

        val sepOpt = SeasonUtil.defaultSeasonOption(sep)
        assertEquals(SeasonType.THU_DONG, sepOpt.type)
        assertEquals(2026, sepOpt.year)

        val novOpt = SeasonUtil.defaultSeasonOption(nov)
        assertEquals(SeasonType.DONG_XUAN, novOpt.type)
        assertEquals(2027, novOpt.year)

        val febOpt = SeasonUtil.defaultSeasonOption(feb)
        assertEquals(SeasonType.DONG_XUAN, febOpt.type)
        assertEquals(2026, febOpt.year)
    }
}
