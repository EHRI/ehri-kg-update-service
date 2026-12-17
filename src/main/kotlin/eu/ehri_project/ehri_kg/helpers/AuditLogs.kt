package eu.ehri_project.ehri_kg.helpers

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.LoggerContext
import ch.qos.logback.classic.encoder.PatternLayoutEncoder
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.rolling.RollingFileAppender
import ch.qos.logback.core.rolling.TimeBasedRollingPolicy
import eu.ehri_project.ehri_kg.model.EHRIEvent
import io.github.oshai.kotlinlogging.KotlinLogging
import org.slf4j.LoggerFactory
import java.io.File

/**
 * The update service's record of what it did, in files of their own:
 * - `events.log`: each event received, one line per item, with what became of it: processed, failed, skipped (as
 *   processed successfully before) or ignored (as of an unsupported type);
 * - `sparql.log`: each SPARQL update executed against the triple store, after a comment naming the event and item, so
 *   that the file is itself a SPARQL update request.
 *
 * The files roll over daily, the old ones compressed. Their loggers write nothing until [enable] is called, so that
 * tests leave no files.
 */
object AuditLogs {
    const val EVENTS = "ehriKg.events"
    const val SPARQL = "ehriKg.sparql"
    private const val TIME = "%d{yyyy-MM-dd'T'HH:mm:ss.SSSXXX}"

    private val events = KotlinLogging.logger(EVENTS)
    private val sparql = KotlinLogging.logger(SPARQL)

    /** Writes the logs to [dir], creating it if need be. */
    fun enable(dir: File) {
        val context = LoggerFactory.getILoggerFactory() as LoggerContext
        attach(context, EVENTS, File(dir, "events"), "$TIME %msg%n")
        attach(context, SPARQL, File(dir, "sparql"), "# $TIME %msg%n%n")
    }

    /** Stops writing the logs, closing their files. */
    fun disable() {
        val context = LoggerFactory.getILoggerFactory() as LoggerContext
        listOf(EVENTS, SPARQL).forEach { name ->
            context.getLogger(name).getAppender(name)?.let { it.stop(); context.getLogger(name).detachAppender(it) }
        }
    }

    /** Records what became of an event's item: processed, failed, skipped or ignored. */
    fun event(event: EHRIEvent, outcome: String) =
        events.info { "${event.eventId} ${event.eventType} ${event.type} ${event.id} $outcome" }

    /** Records an update executed for an event's item. */
    fun update(event: EHRIEvent?, statement: String) =
        sparql.info {
            (event?.let { "${it.eventId} ${it.eventType} ${it.type} ${it.id}" } ?: "no event") +
                "\n${statement.trimEnd()}\n;"
        }

    private fun attach(context: LoggerContext, name: String, base: File, pattern: String) {
        val logger = context.getLogger(name)
        if (logger.getAppender(name) != null) return
        val encoder = PatternLayoutEncoder().apply {
            this.context = context
            this.pattern = pattern
            start()
        }
        val appender = RollingFileAppender<ILoggingEvent>().apply {
            this.context = context
            this.name = name
            this.file = "${base.path}.log"
            this.encoder = encoder
        }
        appender.rollingPolicy = TimeBasedRollingPolicy<ILoggingEvent>().apply {
            this.context = context
            fileNamePattern = "${base.path}.%d{yyyy-MM-dd}.log.gz"
            setParent(appender)
            start()
        }
        appender.start()
        logger.addAppender(appender)
        logger.level = Level.INFO
    }
}
