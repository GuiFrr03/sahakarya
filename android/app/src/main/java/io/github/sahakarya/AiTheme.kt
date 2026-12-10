package io.github.sahakarya

import android.graphics.Color

/**
 * Which AI is in control, and the colours its edge glow and pill use.
 *
 * The relay may send the AI's name with each command ("ai" or "client" field). Older relays send
 * nothing, so that case falls back to the plain Sahakarya look and the word "AI".
 */
data class AiTheme(
    val name: String,
    /** Bright colours the glow sweeps through, in order. */
    val colors: IntArray,
    /** Colour of the dot and Stop text in the pill. */
    val accent: Int,
    /** Light companion colour for the Stop text. */
    val light: Int,
) {
    companion object {
        private fun c(hex: String) = Color.parseColor(hex)

        val CLAUDE = AiTheme("Claude", intArrayOf(c("#D97757"), c("#FFC2A3"), c("#B8532F")), c("#D97757"), c("#FFC2A3"))

        /** Google's four colours. */
        val GEMINI = AiTheme(
            "Gemini",
            intArrayOf(c("#4285F4"), c("#EA4335"), c("#FBBC05"), c("#34A853")),
            c("#4285F4"), c("#8AB4F8"),
        )

        val CHATGPT = AiTheme("ChatGPT", intArrayOf(c("#10A37F"), c("#7FE3C4"), c("#0B6E56")), c("#10A37F"), c("#7FE3C4"))

        /** Unknown or unnamed AI: Sahakarya's own warm glow. */
        fun generic(name: String = "AI") = AiTheme(name, CLAUDE.colors, CLAUDE.accent, CLAUDE.light)

        /** Picks a theme from whatever name the relay reports, e.g. "gemini-spark" or "claude-ai". */
        fun from(raw: String?): AiTheme {
            val r = raw?.trim().orEmpty()
            val k = r.lowercase()
            return when {
                k.isEmpty() -> generic()
                "gemini" in k || "google" in k || "bard" in k -> GEMINI
                "claude" in k || "anthropic" in k -> CLAUDE
                "chatgpt" in k || "openai" in k || "gpt" in k -> CHATGPT
                else -> generic(r.take(20).replaceFirstChar { it.uppercase() })
            }
        }
    }
}
