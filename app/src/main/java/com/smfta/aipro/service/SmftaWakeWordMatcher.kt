package com.smfta.aipro.service

import com.smfta.aipro.model.SmftaSettings
import org.json.JSONArray
import org.json.JSONObject

data class WakeMatchResult(
    val matched: Boolean,
    val wakeWord: String?, // "SMFT" or "My Agent"
    val commandAfterWakeWord: String,
    val normalizedTranscript: String
) {
    val commandText: String
        get() = commandAfterWakeWord
}

object SmftaWakeWordMatcher {

    private const val GREETING_PREFIX =
        """(?:(?:hello|hey|hi|okay|ok|হ্যালো|হেলো|হাই|এই|শোনো|শুনুন|ওকে)[,\s]+)?"""

    private val smftRegex = Regex(
        pattern = """^(?:.*?[,\s])?${GREETING_PREFIX}(?:smfta|smft|s\.m\.f\.t\.?|s\s+m\s+f\s+t|smf\s*t|sm\s*ft|s\s+m\s+f\s+d|smfd|s\s+m\s+f|smf|s\s+m\s+t|s\.m\.t\.?|smt|এসএমএফটিএ|এসএমএফটি|এস\s*এম\s*এফ\s*টি|এস\s*এম\s*এফ\s*ডি|এস\s*এম\s*এফ|এসএমটি|এস\s*এম\s*টি)(?=$|[,:.!?\s])[,:.!?\s]*(.*)$""",
        option = RegexOption.IGNORE_CASE
    )

    private val myAgentRegex = Regex(
        pattern = """^(?:.*?[,\s])?${GREETING_PREFIX}(?:my\s+agent|my\s+a\s*gent|mi\s+agent|mai\s+agent|agent|মাই\s*এজেন্ট|আমার\s*এজেন্ট|মাই\s*এজেন|আমার\s*এজেন|এজেন্ট)(?=$|[,:.!?\s])[,:.!?\s]*(.*)$""",
        option = RegexOption.IGNORE_CASE
    )

    fun match(
        transcript: String?,
        settings: SmftaSettings
    ): WakeMatchResult = matchTranscript(
        rawTranscript = transcript,
        wakeWordEnabled = settings.wakeWordEnabled,
        smftEnabled = settings.smftWakeWordEnabled,
        myAgentEnabled = settings.myAgentWakeWordEnabled
    )

    fun matchCandidates(
        candidates: List<String>,
        settings: SmftaSettings
    ): WakeMatchResult {
        val cleanList = candidates.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleanList.isEmpty()) {
            return WakeMatchResult(
                matched = false,
                wakeWord = null,
                commandAfterWakeWord = "",
                normalizedTranscript = ""
            )
        }
        var bestWakeOnly: WakeMatchResult? = null
        for (candidate in cleanList) {
            val res = match(candidate, settings)
            if (res.matched) {
                if (res.commandAfterWakeWord.isNotBlank()) {
                    return res
                }
                if (bestWakeOnly == null) {
                    bestWakeOnly = res
                }
            }
        }
        return bestWakeOnly ?: match(cleanList.first(), settings)
    }

    fun matchTranscript(
        rawTranscript: String?,
        wakeWordEnabled: Boolean,
        smftEnabled: Boolean,
        myAgentEnabled: Boolean
    ): WakeMatchResult {
        val cleaned = rawTranscript?.trim()?.replace(Regex("""\s+"""), " ").orEmpty()
        if (cleaned.isEmpty() || !wakeWordEnabled) {
            return WakeMatchResult(
                matched = false,
                wakeWord = null,
                commandAfterWakeWord = "",
                normalizedTranscript = cleaned
            )
        }

        if (smftEnabled) {
            val match = smftRegex.find(cleaned)
            if (match != null) {
                val trailing = match.groupValues.getOrNull(1)?.trim().orEmpty()
                return WakeMatchResult(
                    matched = true,
                    wakeWord = "SMFT",
                    commandAfterWakeWord = trailing,
                    normalizedTranscript = cleaned
                )
            }
        }

        if (myAgentEnabled) {
            val match = myAgentRegex.find(cleaned)
            if (match != null) {
                val trailing = match.groupValues.getOrNull(1)?.trim().orEmpty()
                return WakeMatchResult(
                    matched = true,
                    wakeWord = "My Agent",
                    commandAfterWakeWord = trailing,
                    normalizedTranscript = cleaned
                )
            }
        }

        return WakeMatchResult(
            matched = false,
            wakeWord = null,
            commandAfterWakeWord = "",
            normalizedTranscript = cleaned
        )
    }

    /**
     * Extracts `⟦ANDROID_ACTION:{...}⟧` JSON commands from AI output.
     */
    fun extractAutomationDirectives(rawAiText: String): Pair<String, List<JSONObject>> {
        val regex = Regex("""⟦ANDROID_ACTION:\s*(\{[\s\S]*?\})\s*⟧""")
        val commands = mutableListOf<JSONObject>()
        regex.findAll(rawAiText).forEach { match ->
            val rawJson = match.groupValues.getOrNull(1)?.trim().orEmpty()
            if (rawJson.isNotEmpty()) {
                try {
                    commands.add(JSONObject(rawJson))
                } catch (_: Throwable) {
                    // Ignore invalid JSON directive
                }
            }
        }
        val cleanText = rawAiText.replace(regex, "").trim()
        return cleanText to commands
    }

    /**
     * Infers direct phone automation JSON command from natural voice transcript when the user
     * gives a direct device instruction (e.g. "open WhatsApp", "click Send", "scroll down", "go back").
     */
    fun inferDirectCommandFromSpeech(query: String): JSONObject? {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return null

        val multiParts = trimmed.split(Regex("""\s+(?:and\s+then|then|তারপর|এরপর)\s+""", RegexOption.IGNORE_CASE))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        if (multiParts.size > 1) {
            val stepsArr = JSONArray()
            multiParts.forEach { part ->
                val single = inferSingleCommand(part)
                if (single != null && single.optString("type") != "multi_step") {
                    stepsArr.put(single)
                }
            }
            if (stepsArr.length() > 1) {
                return JSONObject().apply {
                    put("type", "multi_step")
                    put("steps", stepsArr)
                }
            }
        }

        return inferSingleCommand(trimmed)
    }

    private fun inferSingleCommand(q: String): JSONObject? {
        if (Regex("""^(?:go\s+back|navigate\s+back|back|পেছনে\s+যাও|ব্যাকে\s+যাও|ব্যাক\s+করো)$""", RegexOption.IGNORE_CASE).matches(q)) {
            return JSONObject().put("type", "back")
        }
        if (Regex("""^(?:read\s+(?:the\s+)?screen|read\s+ui|what(?:'s|\s+is)\s+on\s+(?:my\s+|the\s+)?screen|স্ক্রিনে\s+কী\s+আছে|স্ক্রিন\s+পড়ো)$""", RegexOption.IGNORE_CASE).matches(q)) {
            return JSONObject().put("type", "read_ui")
        }
        val scrollMatch = Regex("""^(?:scroll|swipe|স্ক্রল\s+করো|স্ক্রল)\s+(up|down|left|right|উপরে|নিচে|বামে|ডানে)$""", RegexOption.IGNORE_CASE).find(q)
        if (scrollMatch != null) {
            val rawDir = scrollMatch.groupValues[1].lowercase()
            val dir = when (rawDir) {
                "up", "উপরে" -> "up"
                "left", "বামে" -> "left"
                "right", "ডানে" -> "right"
                else -> "down"
            }
            return JSONObject().put("type", "scroll").put("direction", dir)
        }
        val openMatch = Regex("""^(?:open|launch|start)\s+(?:app\s+)?([a-zA-Z0-9_. +&-]{2,40})$""", RegexOption.IGNORE_CASE).find(q)
            ?: Regex("""^([a-zA-Z0-9_. +&-]{2,40})\s+(?:অ্যাপ\s+)?(?:ওপেন\s+করো|খোলো|চালু\s+করো)$""", RegexOption.IGNORE_CASE).find(q)
        if (openMatch != null) {
            val target = openMatch.groupValues[1].trim()
            return JSONObject().put("type", "open_app").put("target", target)
        }
        val clickMatch = Regex("""^(?:click|tap|press)\s+(?:on\s+)?(?:button\s+)?["']?([^"']+?)["']?$""", RegexOption.IGNORE_CASE).find(q)
            ?: Regex("""^["']?([^"']+?)["']?\s+(?:বাটনে\s+)?(?:ক্লিক\s+করো|ট্যাপ\s+করো)$""", RegexOption.IGNORE_CASE).find(q)
        if (clickMatch != null) {
            return JSONObject().put("type", "click").put("target", clickMatch.groupValues[1].trim())
        }
        val typeMatch = Regex("""^(?:type|enter|write|input)\s+["']?(.+?)["']?(?:\s+in\s+(.+))?$""", RegexOption.IGNORE_CASE).find(q)
        if (typeMatch != null) {
            return JSONObject().apply {
                put("type", "enter_text")
                put("text", typeMatch.groupValues[1].trim())
                val targetField = typeMatch.groupValues.getOrNull(2)?.trim().orEmpty()
                if (targetField.isNotEmpty()) put("target", targetField)
            }
        }
        val navMatch = Regex("""^(?:navigate\s+to|go\s+to)\s+(home|recents|notifications|settings|https?://\S+)$""", RegexOption.IGNORE_CASE).find(q)
        if (navMatch != null) {
            return JSONObject().put("type", "navigate").put("target", navMatch.groupValues[1].trim())
        }
        return null
    }
}
