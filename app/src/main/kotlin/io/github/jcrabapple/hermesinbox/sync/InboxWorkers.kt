package io.github.jcrabapple.hermesinbox.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

class InboxDeltaSyncWorker(
    appContext: Context,
    params: WorkerParameters,
    private val syncCoordinator: SyncCoordinator,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result =
        if (syncCoordinator.syncAll(postMissedNotifications = true)) Result.success() else Result.retry()
}

class OutboundMutationFlushWorker(
    appContext: Context,
    params: WorkerParameters,
    private val syncCoordinator: SyncCoordinator,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result =
        if (syncCoordinator.flushOutbox()) Result.success() else Result.retry()
}

class PeriodicReconcileWorker(
    appContext: Context,
    params: WorkerParameters,
    private val syncCoordinator: SyncCoordinator,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result =
        if (syncCoordinator.syncAll(postMissedNotifications = true)) Result.success() else Result.retry()
}

class InboxWorkerFactory(
    private val syncCoordinator: SyncCoordinator,
) : WorkerFactory() {
    override fun createWorker(
        appContext: Context,
        workerClassName: String,
        workerParameters: WorkerParameters,
    ): ListenableWorker? = when (workerClassName) {
        InboxDeltaSyncWorker::class.java.name -> InboxDeltaSyncWorker(appContext, workerParameters, syncCoordinator)
        OutboundMutationFlushWorker::class.java.name -> OutboundMutationFlushWorker(appContext, workerParameters, syncCoordinator)
        PeriodicReconcileWorker::class.java.name -> PeriodicReconcileWorker(appContext, workerParameters, syncCoordinator)
        else -> null
    }
}

object InboxWorkers {
    private const val DELTA_WORK = "hermes_inbox_delta_sync"
    private const val FLUSH_WORK = "hermes_inbox_outbox_flush"
    private const val PERIODIC_WORK = "hermes_inbox_periodic_reconcile"

    private val connectedConstraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    fun enqueueDeltaSync(context: Context) {
        runCatching {
            val req = OneTimeWorkRequestBuilder<InboxDeltaSyncWorker>()
                .setConstraints(connectedConstraints)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(DELTA_WORK, ExistingWorkPolicy.APPEND_OR_REPLACE, req)
        }
    }

    fun enqueueMutationFlush(context: Context) {
        runCatching {
            val req = OneTimeWorkRequestBuilder<OutboundMutationFlushWorker>()
                .setConstraints(connectedConstraints)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(FLUSH_WORK, ExistingWorkPolicy.APPEND_OR_REPLACE, req)
        }
    }

    fun schedulePeriodicReconcile(context: Context) {
        runCatching {
            val req = PeriodicWorkRequestBuilder<PeriodicReconcileWorker>(15, TimeUnit.MINUTES)
                .setConstraints(connectedConstraints)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(PERIODIC_WORK, ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }
}
