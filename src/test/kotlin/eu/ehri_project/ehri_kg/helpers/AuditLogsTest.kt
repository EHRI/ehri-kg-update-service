package eu.ehri_project.ehri_kg.helpers

import eu.ehri_project.ehri_kg.model.EHRIEvent
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AuditLogsTest {

    @TempDir
    lateinit var dir: File

    private val event = EHRIEvent("evt-1", "update-event", "2026-01-01T00:00:00Z", "gb", "Country")

    @AfterTest
    fun disable() = AuditLogs.disable()

    @Test
    fun `nothing is written until the logs are enabled`() {
        AuditLogs.event(event, "processed")
        assertFalse(File(dir, "events.log").exists())
    }

    @Test
    fun `events are logged with the item and what became of it`() {
        AuditLogs.enable(dir)
        AuditLogs.event(event, "processed")
        AuditLogs.event(event.copy(eventId = "evt-2"), "skipped")
        AuditLogs.disable()

        val lines = File(dir, "events.log").readLines()
        assertEquals(2, lines.size)
        assertTrue(Regex("""^\d{4}-\d\d-\d\dT\S+ evt-1 update-event Country gb processed$""").matches(lines[0]), lines[0])
        assertTrue(lines[1].endsWith(" evt-2 update-event Country gb skipped"), lines[1])
    }

    @Test
    fun `the updates are logged as a SPARQL update request, each after a comment naming its event and item`() {
        AuditLogs.enable(dir)
        AuditLogs.update(event, "DELETE WHERE { <http://example.org/gb> ?p ?o }\n")
        AuditLogs.update(event, "INSERT DATA { <http://example.org/gb> <http://example.org/p> \"o\" }")
        AuditLogs.disable()

        val log = File(dir, "sparql.log").readText()
        val comments = log.lines().filter { it.startsWith("#") }
        assertEquals(2, comments.size)
        assertTrue(comments.all { it.endsWith(" evt-1 update-event Country gb") }, log)
        org.apache.jena.update.UpdateFactory.create(log)
    }
}
