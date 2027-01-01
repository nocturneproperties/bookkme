package library.scheduler

import com.bookk.core.trace.Trace
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.slf4j.Logger
import kotlin.time.measureTime

internal class JobRunner(
    private val jobs: List<ScheduledJob>,
    dispatcher: CoroutineDispatcher,
    private val logger: Logger,
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher + CoroutineName("scheduler"))

    fun start() {
        jobs.forEach { job ->
            scope.launch(CoroutineName(job.name)) {
                delay(job.initialDelay)
                while (isActive) {
                    withContext(Trace.start("job:${job.name}")) { runOnce(job) }
                    delay(job.interval)
                }
            }
        }
    }

    fun stop() {
        scope.cancel()
    }

    private suspend fun runOnce(job: ScheduledJob) {
        try {
            val duration = measureTime { job.action() }
            if (job.logSuccessfulRuns) logger.debug("Scheduled job '${job.name}' completed in $duration")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            logger.error("Scheduled job '${job.name}' failed", e)
        }
    }
}
