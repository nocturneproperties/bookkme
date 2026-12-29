package library.outbox

import com.bookk.core.coroutines.ticks
import com.bookk.core.data.eventstreaming.EventMonitor
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.log.causeTypes
import io.ktor.util.logging.KtorSimpleLogger
import io.micrometer.core.instrument.Gauge
import io.micrometer.core.instrument.MeterRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import library.outbox.datasource.OutboxEventDataSource
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.DurationUnit
import kotlin.time.Instant

class OutboxMonitor(
    private val outboxEventDataSource: OutboxEventDataSource,
    private val transactionManager: TransactionManager,
    private val meterRegistry: MeterRegistry,
    private val serviceName: String,
    private val interval: Duration = DEFAULT_INTERVAL,
    private val clock: Clock = Clock.System,
) : EventMonitor {

    private val logger = KtorSimpleLogger("OutboxMonitor")

    @Volatile
    private var oldestCreatedAt: Instant? = null

    override fun start(scope: CoroutineScope) {
        registerGauge()
        ticks(interval)
            .onEach { readOldest() }
            .launchIn(scope)
    }

    private fun registerGauge() {
        Gauge.builder(OLDEST_EVENT_AGE_METRIC, ::oldestAgeInSeconds)
            .description("How long the oldest event in outbox_event has waited for its delivery")
            .baseUnit("seconds")
            .tag(SERVICE_TAG, serviceName)
            .register(meterRegistry)
    }

    private fun oldestAgeInSeconds(): Double {
        return oldestCreatedAt?.let { (clock.now() - it).toDouble(DurationUnit.SECONDS) } ?: 0.0
    }

    private suspend fun readOldest() {
        transactionManager.transaction { outboxEventDataSource.getOldestCreatedAt() }
            .onSuccess { oldestCreatedAt = it }
            .onFailure {
                logger.error("Failed to read the oldest outbox event of {}. Error: {}", serviceName, it.causeTypes())
            }
    }

    companion object {
        const val OLDEST_EVENT_AGE_METRIC = "outbox.oldest.event.age"
        private const val SERVICE_TAG = "service"
        private val DEFAULT_INTERVAL = 30.seconds
    }
}
