package org.emergencyham.androidgateway.messaging

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.emergencyham.androidgateway.data.GatewayDao
import org.emergencyham.androidgateway.data.GatewayDatabase
import org.emergencyham.androidgateway.data.ProximityAction
import org.emergencyham.androidgateway.data.ProximityDelivery
import org.emergencyham.androidgateway.settings.StationSettings

internal class ProximityQueueRunner(
    private val dao: GatewayDao,
    private val settings: suspend () -> StationSettings,
    private val prepare: suspend (ProximityAction, ProximityDelivery) -> ProximityPreparation,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()
    private var recovered = false
    private val startedAt = clock()

    suspend fun process(): Boolean = mutex.withLock {
        if (!recovered) {
            dao.recoverInterruptedOutbound(clock(), startedAt)
            dao.recoverInterruptedProximityActions(clock())
            recovered = true
        }
        try {
            val currentSettings = settings()
            val planner = ProximityDeliveryPlanner(dao)
            ProximityActionProcessor(dao, { action ->
                planner.plan(action, currentSettings, clock()).fold(
                    onSuccess = { ProximityPlan.Ready(it) },
                    onFailure = { ProximityPlan.Rejected(it.message ?: "Could not resolve destination.") },
                )
            }, clock).processPending()
            ProximityDeliveryProcessor(dao, prepare, clock).processPending()
            dao.getPendingProximityActions().isNotEmpty()
        } catch (error: Exception) {
            withContext(NonCancellable) { dao.recoverInterruptedProximityActions(clock()) }
            throw error
        }
    }
}

internal object ProximityQueueRuntime {
    private const val WORK_NAME = "ehn_proximity_actions"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val wakeups = Channel<Unit>(Channel.CONFLATED)
    private var runner: ProximityQueueRunner? = null

    @Synchronized
    fun start(context: Context) {
        if (runner != null) return
        val app = context.applicationContext
        val dao = GatewayDatabase.get(app).gatewayDao()
        val gateway = AndroidProximityGateway(app)
        val transport = ProximityEhnTransport(dao, gateway)
        runner = ProximityQueueRunner(dao, gateway::settings, transport::prepare)
        scope.launch {
            while (isActive) {
                try {
                    dao.observePendingProximityActionIds().distinctUntilChanged().collect { ids ->
                        if (ids.isNotEmpty()) {
                            WorkManager.getInstance(app).enqueueUniqueWork(
                                WORK_NAME, ExistingWorkPolicy.KEEP,
                                OneTimeWorkRequestBuilder<ProximityQueueWorker>()
                                    .setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.SECONDS).build(),
                            )
                            wakeups.trySend(Unit)
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Log.e("ProximityQueue", "Could not observe or schedule proximity actions", error)
                    delay(10_000)
                }
            }
        }
        scope.launch {
            for (ignored in wakeups) {
                do {
                    val pending = try {
                        processOnce(app)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        Log.e("ProximityQueue", "Could not process proximity actions", error)
                        true
                    }
                    if (pending) withTimeoutOrNull(10_000) { wakeups.receive() }
                } while (pending)
            }
        }
        wakeups.trySend(Unit)
    }

    suspend fun processOnce(context: Context): Boolean {
        start(context)
        return checkNotNull(runner).process()
    }
}

class ProximityQueueWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = try {
        if (ProximityQueueRuntime.processOnce(applicationContext)) Result.retry() else Result.success()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Log.e("ProximityQueue", "Background proximity retry failed", error)
        Result.retry()
    }
}

class GatewayApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        ProximityQueueRuntime.start(this)
    }
}
