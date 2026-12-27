package com.bookk.core.data.eventstreaming.impl

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.AppenderBase
import org.slf4j.LoggerFactory
import java.util.concurrent.ConcurrentLinkedQueue

internal class CapturedLog(loggerName: String) : AutoCloseable {

    private val events = ConcurrentLinkedQueue<ILoggingEvent>()
    private val logger = LoggerFactory.getLogger(loggerName) as Logger
    private val appender = object : AppenderBase<ILoggingEvent>() {
        override fun append(event: ILoggingEvent) {
            events += event
        }
    }

    init {
        appender.start()
        logger.addAppender(appender)
    }

    fun linesVisibleInProduction(containing: String): List<String> {
        return events
            .filter { it.level.isGreaterOrEqual(Level.INFO) }
            .map { it.formattedMessage }
            .filter { containing in it }
    }

    override fun close() {
        logger.detachAppender(appender)
    }
}
