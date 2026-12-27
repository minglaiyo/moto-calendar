package io.github.minglaiyo.calendar

import io.github.minglaiyo.calendar.domain.SearchQuery
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchQueryTest {

    @Test
    fun matchesTitleLocationAndDescription() {
        assertTrue(SearchQuery.matches("项目会议", "三楼", null, "会议"))
        assertTrue(SearchQuery.matches("项目会议", "三楼会议室", null, "三楼"))
        assertTrue(SearchQuery.matches("聚餐", null, "带上身份证", "身份证"))
        assertFalse(SearchQuery.matches("聚餐", "火锅店", "AA 制", "会议"))
    }

    @Test
    fun multiTokenIsAndAcrossFields() {
        assertTrue(SearchQuery.matches("项目会议", "三楼", null, "项目 三楼"))
        assertFalse(SearchQuery.matches("项目会议", "三楼", null, "项目 四楼"))
    }

    @Test
    fun caseInsensitiveAndBlankQuery() {
        assertTrue(SearchQuery.matches("Team Meeting", null, null, "meeting"))
        assertFalse(SearchQuery.matches("Team Meeting", null, null, "  "))
        assertFalse(SearchQuery.matches("Team Meeting", null, null, ""))
    }
}
