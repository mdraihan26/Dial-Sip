package com.example.sip

/**
 * T9 keypad search matcher for smart dialing (Google Phone style).
 */
object T9Search {
    private val charToDigit = mapOf(
        'a' to '2', 'b' to '2', 'c' to '2',
        'd' to '3', 'e' to '3', 'f' to '3',
        'g' to '4', 'h' to '4', 'i' to '4',
        'j' to '5', 'k' to '5', 'l' to '5',
        'm' to '6', 'n' to '6', 'o' to '6',
        'p' to '7', 'q' to '7', 'r' to '7', 's' to '7',
        't' to '8', 'u' to '8', 'v' to '8',
        'w' to '9', 'x' to '9', 'y' to '9', 'z' to '9'
    )

    fun toDigits(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text.lowercase()) {
            when {
                ch.isDigit() -> sb.append(ch)
                charToDigit.containsKey(ch) -> sb.append(charToDigit[ch])
            }
        }
        return sb.toString()
    }

    fun matches(query: String, name: String, number: String): Boolean {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return true
        if (name.lowercase().contains(q)) return true
        val cleanedNum = number.replace(Regex("[^0-9+*#]"), "")
        val cleanedQuery = q.replace(Regex("[^0-9+*#]"), "")
        if (cleanedQuery.isNotEmpty() && cleanedNum.contains(cleanedQuery)) return true
        val queryDigits = q.filter { it.isDigit() }
        if (queryDigits.isNotEmpty() && queryDigits.length == q.length) {
            return toDigits(name).contains(queryDigits)
        }
        return false
    }
}
