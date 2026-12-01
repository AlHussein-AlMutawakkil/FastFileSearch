package com.example.fastfilesearch.ai

/**
 * Filters out <think>...</think> and <thought>...</thought> blocks (and any stray closing tags)
 * from streamed token chunks across arbitrary token boundaries.
 */
class ThoughtStreamCleaner {

    private var insideThinkTag = false
    private val buffer = StringBuilder()

    @Synchronized
    fun filterChunk(chunk: String): String {
        if (chunk.isEmpty()) return ""
        buffer.append(chunk)

        val output = StringBuilder()

        while (buffer.isNotEmpty()) {
            if (!insideThinkTag) {
                val thinkStart = buffer.indexOf("<think>")
                val thoughtStart = buffer.indexOf("<thought>")
                val strayThinkEnd = buffer.indexOf("</think>")
                val strayThoughtEnd = buffer.indexOf("</thought>")

                val candidates = listOfNotNull(
                    thinkStart.takeIf { it != -1 }?.let { it to 7 to true },
                    thoughtStart.takeIf { it != -1 }?.let { it to 9 to true },
                    strayThinkEnd.takeIf { it != -1 }?.let { it to 8 to false },
                    strayThoughtEnd.takeIf { it != -1 }?.let { it to 10 to false }
                )

                val earliest = candidates.minByOrNull { it.first.first }

                if (earliest == null) {
                    val lastOpenBracket = buffer.lastIndexOf('<')
                    if (lastOpenBracket != -1 && lastOpenBracket >= buffer.length - 10) {
                        val potentialTag = buffer.substring(lastOpenBracket)
                        if ("<think>".startsWith(potentialTag) ||
                            "<thought>".startsWith(potentialTag) ||
                            "</think>".startsWith(potentialTag) ||
                            "</thought>".startsWith(potentialTag)
                        ) {
                            output.append(buffer.substring(0, lastOpenBracket))
                            val partial = buffer.substring(lastOpenBracket)
                            buffer.clear()
                            buffer.append(partial)
                            break
                        }
                    }
                    output.append(buffer.toString())
                    buffer.clear()
                } else {
                    val (posAndLen, entersThink) = earliest
                    val (pos, len) = posAndLen
                    output.append(buffer.substring(0, pos))
                    buffer.delete(0, pos + len)
                    if (entersThink) {
                        insideThinkTag = true
                    }
                }
            } else {
                val thinkEnd = buffer.indexOf("</think>")
                val thoughtEnd = buffer.indexOf("</thought>")

                val firstTagEnd = when {
                    thinkEnd != -1 && thoughtEnd != -1 -> minOf(thinkEnd, thoughtEnd)
                    thinkEnd != -1 -> thinkEnd
                    thoughtEnd != -1 -> thoughtEnd
                    else -> -1
                }

                if (firstTagEnd == -1) {
                    val lastOpenBracket = buffer.lastIndexOf('<')
                    if (lastOpenBracket != -1 && lastOpenBracket >= buffer.length - 10) {
                        val partial = buffer.substring(lastOpenBracket)
                        if ("</think>".startsWith(partial) || "</thought>".startsWith(partial)) {
                            buffer.clear()
                            buffer.append(partial)
                            break
                        }
                    }
                    buffer.clear()
                } else {
                    val isThinkEnd = thinkEnd == firstTagEnd
                    val tagLen = if (isThinkEnd) 8 else 10
                    buffer.delete(0, firstTagEnd + tagLen)
                    insideThinkTag = false
                }
            }
        }

        return output.toString()
    }

    @Synchronized
    fun flush(): String {
        val remaining = if (!insideThinkTag) buffer.toString() else ""
        buffer.clear()
        insideThinkTag = false
        return remaining
    }

    @Synchronized
    fun reset() {
        buffer.clear()
        insideThinkTag = false
    }
}
