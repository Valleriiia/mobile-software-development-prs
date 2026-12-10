package app.energymonitor.domain

import java.security.MessageDigest

/** Відбиток сертифіката підпису у вигляді, який друкують keytool і apksigner. */
object CertificateFingerprint {

    /** SHA-256 у форматі "AB:CD:…" (великі літери, двокрапки між байтами). */
    fun sha256(certificate: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(certificate).joinToString(":") { "%02X".format(it) }

    /** Скорочена форма відбитка для відображення в UI (перші 8 байтів). */
    fun short(fingerprint: String, bytes: Int = 8): String {
        val parts = fingerprint.split(':')
        return if (parts.size <= bytes) fingerprint else parts.take(bytes).joinToString(":") + "…"
    }
}
