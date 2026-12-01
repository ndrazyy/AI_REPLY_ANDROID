package id.ndrazy.aireply

object MessageRules {
    private val questionWords = Regex(
        "(?i)\\b(apa|apakah|siapa|kapan|dimana|di mana|kemana|ke mana|mengapa|kenapa|bagaimana|berapa|mana|tolong jawab|minta jawaban|jawab ini|soal|jelaskan|sebutkan|tentukan|hitung|pilihlah|manakah|benar|tepat|termasuk|bukan|uraikan|tuliskan|bandingkan|definisikan|lengkapi|urutkan|what|who|when|where|why|how|which|please answer)\\b"
    )
    private val sensitiveWords = Regex(
        "(?i)\\b(otp|one[- ]time password|verification code|kode verifikasi|kode keamanan|security code|password|kata sandi|pin)\\b"
    )
    private val options = Regex("(?i)(^|\\s)[A-E][).:\\-]\\s+\\S+")

    fun isSensitiveMessage(text: String): Boolean = sensitiveWords.containsMatchIn(text)

    fun isEligibleQuestion(text: String): Boolean {
        val normalized = text.trim()
        if (normalized.length < 3 || normalized.length > 2500) return false
        if (isSensitiveMessage(normalized)) return false
        return normalized.contains('?') || questionWords.containsMatchIn(normalized) ||
            options.containsMatchIn(normalized)
    }

    fun isMultipleChoice(text: String): Boolean = options.containsMatchIn(text)
}
