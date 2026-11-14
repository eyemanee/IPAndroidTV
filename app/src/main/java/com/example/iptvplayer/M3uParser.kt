package com.example.iptvplayer

object M3uParser {

    private val attributeRegex = Regex("([A-Za-z0-9_-]+)=\u0022([^\u0022]*)\u0022")

    fun parse(text: String): List<Channel> {
        val channels = mutableListOf<Channel>()
        var pendingName: String? = null
        var pendingAttrs: Map<String, String> = emptyMap()

        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            when {
                line.isEmpty() -> continue
                line.startsWith("#EXTINF") -> {
                    val afterAttributes = line.lastIndexOf('\u0022').coerceAtLeast(0)
                    val comma = line.indexOf(',', afterAttributes)
                    pendingName = if (comma >= 0) line.substring(comma + 1).trim() else null
                    pendingAttrs = attributeRegex.findAll(line)
                        .associate { it.groupValues[1].lowercase() to it.groupValues[2] }
                }
                line.startsWith("#") -> continue
                else -> {
                    channels.add(
                        Channel(
                            name = pendingName?.takeIf { it.isNotEmpty() } ?: line,
                            group = pendingAttrs["group-title"].orEmpty(),
                            url = line,
                            logo = pendingAttrs["tvg-logo"]?.takeIf { it.isNotBlank() }
                        )
                    )
                    pendingName = null
                    pendingAttrs = emptyMap()
                }
            }
        }
        return channels
    }
}
