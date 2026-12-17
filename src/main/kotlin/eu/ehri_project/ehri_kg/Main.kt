package eu.ehri_project.ehri_kg

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.main
import com.github.ajalt.clikt.parameters.groups.OptionGroup
import com.github.ajalt.clikt.parameters.groups.cooccurring
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.required
import eu.ehri_project.ehri_kg.consumers.EHRISSEConsumer
import eu.ehri_project.ehri_kg.database.DatabaseManager
import eu.ehri_project.ehri_kg.helpers.AuditLogs
import eu.ehri_project.ehri_kg.helpers.Config
import eu.ehri_project.ehri_kg.helpers.KafkaEmitter
import eu.ehri_project.ehri_kg.helpers.SourceHelper
import eu.ehri_project.ehri_kg.processors.EHRIUpdatesProcessor
import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.client.HttpClient
import kotlinx.serialization.json.Json
import java.io.File

fun main(args: Array<String>) {
    EhriKgUpdateService().main(args)
}

class EhriKgUpdateService : CliktCommand() {
    val logger = KotlinLogging.logger {}

    val mappingFile by option("-m", "--mapping",
            help="The mapping rules to be processed by shexml-streaming. Default: conf/ehri_sse_mapping.shexml")
        .default("conf/ehri_sse_mapping.shexml")
    val entitiesConfig by option("-c", "--conf",
            help="The properties file with the entities configurations. Default: conf/config.properties")
        .default("conf/config.properties")
    val outputToFile by option("-o", "--output",
            help="File path where to store the reports of this service. Example: output.jsonl")
    val logDir by option("--logDir",
            help="Directory for the events log, events.log, and the log of the SPARQL updates executed, sparql.log, which roll over daily. Default: logs")
        .default("logs")
    val kafkaOptions by KafkaOptions().cooccurring()


    override fun run() {
        val kafkaEmitter = kafkaOptions?.let { KafkaEmitter(it.kafkaServer, it.kafkaTopic) }
        val config = Config(entitiesConfig)
        val lastEventId = config.get("resumeFromEventId").ifEmpty { null }
        val observable = EHRISSEConsumer(mappingFile, lastEventId = lastEventId).processEvents()
        val database = DatabaseManager(config)
        AuditLogs.enable(File(logDir))
        logger.info { "Logging the events to $logDir/events.log and the SPARQL updates to $logDir/sparql.log" }
        HttpClient().use { httpClient ->
            EHRIUpdatesProcessor(config, httpClient)
                .process(observable)
                .blockingGet()
                .blockingForEach { eventReport ->
                    val jsonReport = Json.encodeToString(eventReport)
                    logger.info { "Report for the processed event:\n${jsonReport}" }
                    if (eventReport.receivedEvent.eventId.isNotEmpty()) {
                        outputToFile?.let {
                            val filteredJsonReport = Json.encodeToString(listOf(eventReport))
                            SourceHelper.writeToFile(it, "${filteredJsonReport}\n")
                        }
                        database.insertReport(eventReport)
                    }
                    kafkaEmitter?.sendMessage(jsonReport)
                }
        }
    }
}

class KafkaOptions : OptionGroup() {
    val kafkaServer by option("--kafkaServer",
        help="Kafka topic where to push the reports of this service. Example: localhost:9092").required()
    val kafkaTopic by option("--kafkaTopic",
        help="Kafka topic where to push the reports of this service. Example: my-topic").required()
}