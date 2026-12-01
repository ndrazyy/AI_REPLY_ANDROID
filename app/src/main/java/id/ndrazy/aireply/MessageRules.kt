package id.ndrazy.aireply

object MessageRules {
    private val questionWords = Regex(
        "(?i)\\b(apa|apakah|siapa|kapan|dimana|di mana|kemana|ke mana|mengapa|kenapa|bagaimana|berapa|mana|tolong|bantu|jawab|jawablah|minta jawaban|soal|pertanyaan|jelaskan|sebutkan|tentukan|tentukanlah|hitung|hitunglah|pilih|pilihlah|manakah|benar|tepat|termasuk|bukan|uraikan|tuliskan|bandingkan|definisikan|lengkapi|urutkan|kerjakan|isilah|buatkan|hasil dari|berapa hasil|what|who|when|where|why|how|which|solve|calculate|choose|explain|please answer)\\b"
    )
    private val sensitiveWords = Regex(
        "(?i)\\b(otp|one[- ]time password|verification code|kode verifikasi|kode keamanan|security code|password|kata sandi|pin)\\b"
    )
    private val optionPattern = Regex("(?im)(?:^|\\s)([A-E])\\s*[).:\\-]\\s*([^\\r\\n]+?)(?=(?:\\s+[A-E]\\s*[).:\\-]\\s*)|$)")

    fun isSensitiveMessage(text: String): Boolean = sensitiveWords.containsMatchIn(text)

    fun extractScreenQuestion(text: String): String {
        val lines = text.lineSequence().map { it.trim() }
            .filter { it.isNotBlank() }
            .filterNot { line ->
                line.contains("NDRAZY AI", ignoreCase = true) ||
                    line.contains("Jawaban AI", ignoreCase = true) ||
                    line.contains("TANYA LAGI", ignoreCase = true) ||
                    line.contains("Deteksi Layar", ignoreCase = true) ||
                    line.contains("sedang berpikir", ignoreCase = true) ||
                    line.equals("SALIN", ignoreCase = true) ||
                    line.equals("RESET", ignoreCase = true) ||
                    line.equals("STOP", ignoreCase = true)
            }
            .toList()
        val start = lines.indexOfFirst { it.contains('?') || questionWords.containsMatchIn(it) }
        val candidate = if (start >= 0) lines.drop(start).take(14) else lines
        return candidate.joinToString("\n").take(2500)
    }

    /** Remove only NDRAZY AI's own overlay notification from a screen OCR capture.
     * The rest of the captured screen remains intact and is sent as context.
     */
    fun removeOwnNotificationOverlay(text: String, lastAnswer: String): String {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.toList()
        val hasOwnAnswerHeader = lines.any {
            it.contains("Jawaban AI", true) ||
                it.contains("NDRAZY AI sedang berpikir", true) ||
                it.contains("NDRAZY AI · Sesi layar aktif", true)
        }
        val filtered = lines.filterNot { line ->
            line.contains("NDRAZY AI sedang berpikir", true) ||
                line.contains("NDRAZY AI · Sesi layar aktif", true) ||
                line.equals("MATIKAN AI", true) ||
                line.equals("HIDUPKAN AI", true) ||
                line.equals("SALIN", true) ||
                line.equals("TANYA LAGI", true) ||
                line.contains("Jawaban AI", true)
        }.toMutableList()
        if (hasOwnAnswerHeader && lastAnswer.isNotBlank()) {
            val answerLines = lastAnswer.lineSequence().map { it.trim() }.filter { it.length >= 4 }.toSet()
            filtered.removeAll { it in answerLines }
        }
        return filtered.joinToString("\n")
    }

    fun isEligibleQuestion(text: String): Boolean {
        val normalized = text.trim()
        if (normalized.length < 3 || normalized.length > 3500) return false
        if (isSensitiveMessage(normalized)) return false
        return normalized.contains('?') || questionWords.containsMatchIn(normalized) || isMultipleChoice(normalized)
    }

    fun isMultipleChoice(text: String): Boolean = optionPattern.findAll(text).count() >= 2

    fun optionText(text: String, letter: String): String? {
        val wanted = letter.uppercase()
        return optionPattern.findAll(text)
            .firstOrNull { it.groupValues[1].uppercase() == wanted }
            ?.groupValues?.get(2)
            ?.trim()
            ?.trimEnd('.', ',', ';', ':')
            ?.takeIf { it.isNotBlank() }
    }
}
