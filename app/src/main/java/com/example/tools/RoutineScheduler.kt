package com.example.tools

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

/**
 * Background WorkManager worker that executes scheduled Feri routines even when the UI is closed.
 * Persists status back to RoutineStore and keeps safety guards intact.
 */
class FeriRoutineWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val routineId = inputData.getString(KEY_ROUTINE_ID) ?: return Result.failure()
        val store = RoutineStore(applicationContext)
        val routines = store.load()
        val target = routines.firstOrNull { it.id == routineId } ?: return Result.success()
        if (!target.enabled) return Result.success()

        val updated = routines.map {
            if (it.id == routineId) {
                it.copy(lastRunStatus = "BG_FIRED")
            } else {
                it
            }
        }
        store.save(updated)
        onBackgroundRoutineFired?.invoke(target)
        return Result.success()
    }

    companion object {
        const val KEY_ROUTINE_ID = "routine_id"
        var onBackgroundRoutineFired: ((FeriRoutine) -> Unit)? = null
    }
}

object RoutineScheduler {

    fun parseIntervalMinutes(scheduleSpec: String): Long {
        val upper = scheduleSpec.uppercase()
        return when {
            upper.contains("15M") -> 15L
            upper.contains("30M") -> 30L
            upper.contains("1H") -> 60L
            upper.contains("4H") -> 240L
            upper.contains("DAILY") -> 1440L
            else -> 60L
        }.coerceAtLeast(15L) // WorkManager minimum periodic interval
    }

    fun syncAll(context: Context, routines: List<FeriRoutine>) {
        val wm = runCatching { WorkManager.getInstance(context) }.getOrNull() ?: return
        routines.forEach { r ->
            val workName = uniqueName(r.id)
            if (r.enabled && !r.scheduleSpec.uppercase().startsWith("ON NOTIF")) {
                val intervalMin = parseIntervalMinutes(r.scheduleSpec)
                val req = PeriodicWorkRequestBuilder<FeriRoutineWorker>(intervalMin, TimeUnit.MINUTES)
                    .setInputData(workDataOf(FeriRoutineWorker.KEY_ROUTINE_ID to r.id))
                    .build()
                wm.enqueueUniquePeriodicWork(
                    workName,
                    ExistingPeriodicWorkPolicy.UPDATE,
                    req,
                )
            } else {
                wm.cancelUniqueWork(workName)
            }
        }
    }

    fun cancel(context: Context, routineId: String) {
        runCatching { WorkManager.getInstance(context).cancelUniqueWork(uniqueName(routineId)) }
    }

    private fun uniqueName(id: String): String = "feri_routine_$id"
}
