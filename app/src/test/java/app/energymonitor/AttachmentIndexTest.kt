package app.energymonitor

import app.energymonitor.domain.Attachment
import app.energymonitor.domain.AttachmentIndex
import app.energymonitor.domain.AttachmentKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AttachmentIndexTest {

    private val sample = Attachment(
        id = "a1", meterId = "m1", displayName = "Акт \"№1\"", extension = "pdf",
        kind = AttachmentKind.PDF, mimeType = "application/pdf", addedAtMillis = 1_700_000_000_000L, sizeBytes = 2048
    )

    @Test
    fun `запис і читання повертають ті самі дані`() {
        val other = sample.copy(id = "a2", displayName = "Щит", extension = "jpg", kind = AttachmentKind.IMAGE)
        val result = AttachmentIndex.decode(AttachmentIndex.encode(listOf(sample, other)))
        assertEquals(listOf(sample, other), result.items)
        assertEquals(0, result.skipped)
        assertFalse(result.corrupted)
    }

    @Test
    fun `порожній текст є порожнім індексом`() {
        val result = AttachmentIndex.decode("")
        assertTrue(result.items.isEmpty())
        assertFalse(result.corrupted)
    }

    @Test
    fun `непридатний файл позначається пошкодженим`() {
        listOf("{{{{", "[]", "42", """{"other": []}""", """{"attachments": 5}""").forEach { text ->
            assertTrue("Очікувалося corrupted для: $text", AttachmentIndex.decode(text).corrupted)
        }
    }

    @Test
    fun `пошкоджені записи пропускаються, решта читається`() {
        val text = """{"attachments": [
            {"id":"a1","meterId":"m1","displayName":"Добрий","extension":"pdf","kind":"PDF","mimeType":"application/pdf","addedAt":1,"sizeBytes":10},
            {"id":"a2","meterId":"m1","displayName":"","extension":"pdf","kind":"PDF","mimeType":"x","addedAt":1,"sizeBytes":10},
            {"id":"a3","meterId":"m1","displayName":"Тип","extension":"pdf","kind":"VIDEO","mimeType":"x","addedAt":1,"sizeBytes":10},
            {"id":"a4","meterId":"m1","displayName":"Без розміру","extension":"pdf","kind":"PDF","mimeType":"x","addedAt":1},
            {"id":"a5","meterId":"m1","displayName":"Розмір рядком","extension":"pdf","kind":"PDF","mimeType":"x","addedAt":1,"sizeBytes":"10"},
            7
        ]}"""
        val result = AttachmentIndex.decode(text)
        assertEquals(listOf("a1"), result.items.map { it.id })
        assertEquals(5, result.skipped)
        assertFalse(result.corrupted)
    }
}
