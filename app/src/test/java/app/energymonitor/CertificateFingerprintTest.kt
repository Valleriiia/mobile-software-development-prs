package app.energymonitor

import app.energymonitor.domain.CertificateFingerprint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CertificateFingerprintTest {

    @Test
    fun `відбиток відомого значення збігається з еталоном SHA-256`() {
        // SHA-256 від порожнього вводу — загальновідомий еталон.
        assertEquals(
            "E3:B0:C4:42:98:FC:1C:14:9A:FB:F4:C8:99:6F:B9:24:27:AE:41:E4:64:9B:93:4C:A4:95:99:1B:78:52:B8:55",
            CertificateFingerprint.sha256(ByteArray(0))
        )
        assertEquals(
            "BA:78:16:BF:8F:01:CF:EA:41:41:40:DE:5D:AE:22:23:B0:03:61:A3:96:17:7A:9C:B4:10:FF:61:F2:00:15:AD",
            CertificateFingerprint.sha256("abc".toByteArray())
        )
    }

    @Test
    fun `відбиток має 32 байти через двокрапку у верхньому регістрі`() {
        val fingerprint = CertificateFingerprint.sha256(byteArrayOf(1, 2, 3))
        assertEquals(32, fingerprint.split(':').size)
        assertTrue(fingerprint == fingerprint.uppercase())
        assertTrue(fingerprint.matches(Regex("([0-9A-F]{2}:){31}[0-9A-F]{2}")))
    }

    @Test
    fun `скорочена форма лишає перші байти`() {
        val fingerprint = CertificateFingerprint.sha256("abc".toByteArray())
        assertEquals("BA:78:16:BF:8F:01:CF:EA…", CertificateFingerprint.short(fingerprint))
        assertEquals("BA:78:16…", CertificateFingerprint.short(fingerprint, bytes = 3))
    }

    @Test
    fun `короткий рядок не скорочується`() {
        assertEquals("AA:BB", CertificateFingerprint.short("AA:BB"))
    }
}
