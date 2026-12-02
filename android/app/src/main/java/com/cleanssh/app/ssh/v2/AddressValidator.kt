package com.cleanssh.app.ssh.v2

/** Validates a hostname, IPv4 or IPv6 literal as typed in connection forms. */
internal object AddressValidator {
    fun isValid(value: String): Boolean {
        val text = value.trim()
        if (text.isEmpty() || text.length > 255 || text.any { it.isWhitespace() }) return false
        val withoutZone = if (text.contains('%')) text.substring(0, text.indexOf('%')) else text
        val bare = if (withoutZone.startsWith("[") && withoutZone.endsWith("]")) {
            withoutZone.substring(1, withoutZone.length - 1)
        } else {
            withoutZone
        }
        if (isIpv4(bare)) return true
        if (bare.contains(':')) {
            return bare.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' || it == ':' || it == '.' }
        }
        val labels = bare.split('.')
        return labels.isNotEmpty() && labels.all { label ->
            label.isNotEmpty() &&
                label.length <= 63 &&
                label.first().isLetterOrDigit() &&
                label.last().isLetterOrDigit() &&
                label.all { it.isLetterOrDigit() || it == '-' || it == '_' }
        }
    }

    private fun isIpv4(value: String): Boolean {
        val parts = value.split('.')
        if (parts.size != 4) return false
        return parts.all { part ->
            part.isNotEmpty() && part.length <= 3 &&
                part.all { it.isDigit() } &&
                (part.toIntOrNull() ?: -1) in 0..255
        }
    }
}
