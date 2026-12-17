package com.wusper.dec.engine

object TaskTextExtractor {
    private val QUOTED_PATTERNS = listOf(
        Regex("\"([^\"]{1,120})\""),
        Regex("'([^']{1,120})'"),
        Regex("「([^」]{1,120})」"),
        Regex("『([^』]{1,120})』"),
        Regex("“([^”]{1,120})”"),
    )

    private val KEYWORD_FOLLOW_PATTERN = Regex(
        "(?:輸入|搜尋|搜索|填入|打字|查詢|type|search|enter|input)\\s*[:：]?\\s*([^，。,；;\\n]{1,60})",
        RegexOption.IGNORE_CASE,
    )

    private val URL_OR_EMAIL_PATTERN = Regex("(?:https?://\\S+|[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,})")

    fun extractCandidates(taskPrompt: String, quickSnippets: List<String>): List<String> {
        val results = LinkedHashSet<String>()

        for (pattern in QUOTED_PATTERNS) {
            pattern.findAll(taskPrompt).forEach { m ->
                val value = m.groupValues.getOrNull(1)?.trim().orEmpty()
                if (value.isNotBlank()) results.add(value)
            }
        }

        URL_OR_EMAIL_PATTERN.findAll(taskPrompt).forEach { m ->
            val value = m.value.trim()
            if (value.isNotBlank()) results.add(value)
        }

        KEYWORD_FOLLOW_PATTERN.findAll(taskPrompt).forEach { m ->
            val value = m.groupValues.getOrNull(1)?.trim()?.trim('"', '\'', '「', '」').orEmpty()
            if (value.isNotBlank()) results.add(value)
        }

        quickSnippets.forEach { snippet ->
            val clean = snippet.trim()
            if (clean.isNotBlank()) results.add(clean)
        }

        if (results.isEmpty() && taskPrompt.isNotBlank()) {
            results.add(taskPrompt.trim().take(60))
        }

        return results.toList().take(32)
    }
}
