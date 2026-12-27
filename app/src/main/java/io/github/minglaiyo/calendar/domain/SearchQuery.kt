package io.github.minglaiyo.calendar.domain

/**
 * 事件搜索的纯匹配逻辑：查询按空白拆词，每个词都要在
 * 标题/地点/备注拼成的文本里出现（不分大小写），多词是 AND 关系。
 */
object SearchQuery {

    fun matches(
        title: String,
        location: String?,
        description: String?,
        query: String,
    ): Boolean {
        val tokens = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return false
        val haystack = listOfNotNull(title, location, description)
            .joinToString(separator = "\n")
            .lowercase()
        return tokens.all { token -> haystack.contains(token.lowercase()) }
    }
}
