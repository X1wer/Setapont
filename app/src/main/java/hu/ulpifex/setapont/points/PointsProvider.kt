package hu.ulpifex.setapont.points

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import hu.ulpifex.setapont.Graph
import hu.ulpifex.setapont.core.StepMath
import hu.ulpifex.setapont.data.Repository
import hu.ulpifex.setapont.steps.StepService

/** The interface the games use; described for them in INTEGRACIO.md. Version 1. */
object PointsContract {
    const val API_VERSION = 1
    const val AUTHORITY = "hu.ulpifex.setapont.points"

    const val METHOD_STATUS = "status"
    const val METHOD_SPEND_LEVELS = "spendLevels"
    const val METHOD_LOOKUP = "lookup"

    const val EXTRA_REQUEST_ID = "requestId"
    const val EXTRA_FIRST_LEVEL = "firstLevel"

    const val KEY_API = "api"
    const val KEY_RESULT = "result"
    const val KEY_BALANCE = "balance"
    const val KEY_FIRST_LEVEL = "firstLevel"
    const val KEY_LEVELS = "levels"
    const val KEY_LEVELS_PER_POINT = "levelsPerPoint"
    const val KEY_STEPS_PER_POINT = "stepsPerPoint"
    const val KEY_STEPS_TO_NEXT_POINT = "stepsToNextPoint"

    const val OK = "OK"
    const val ALREADY_DONE = "ALREADY_DONE"
    const val NOT_ENOUGH_POINTS = "NOT_ENOUGH_POINTS"
    const val NOT_FOUND = "NOT_FOUND"
    const val NOT_ALLOWED = "NOT_ALLOWED"
    const val BAD_REQUEST = "BAD_REQUEST"
    const val UNKNOWN_METHOD = "UNKNOWN_METHOD"

    private val REQUEST_ID = Regex("[A-Za-z0-9_-]{8,64}")
    fun validRequestId(id: String?) = id != null && REQUEST_ID.matches(id)
    const val MAX_LEVEL = 10_000_000
}

/**
 * The points provider of the games. Only ContentProvider.call() is used (no tables): `status`, `spendLevels`,
 * `lookup`. Every call is checked first: the calling app (Binder.getCallingUid()) must be on [TrustedCallers]'s
 * list with the right signing certificate; anything else gets NOT_ALLOWED and no data at all.
 */
class PointsProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val uid = Binder.getCallingUid()
        val context = context ?: return result(PointsContract.NOT_ALLOWED)
        val token = Binder.clearCallingIdentity()
        try {
            val graph = Graph.of(context)
            val caller = TrustedCallers.identify(context, uid, graph.debuggable)
                ?: return result(PointsContract.NOT_ALLOWED)
            val repo = graph.repository
            return when (method) {
                PointsContract.METHOD_STATUS -> {
                    refreshSteps(graph)
                    val settings = repo.settings()
                    result(PointsContract.OK).apply {
                        putInt(PointsContract.KEY_BALANCE, repo.balance())
                        putInt(PointsContract.KEY_LEVELS_PER_POINT, settings.levelsPerPoint)
                        putInt(PointsContract.KEY_STEPS_PER_POINT, settings.stepsPerPoint)
                        putInt(PointsContract.KEY_STEPS_TO_NEXT_POINT, StepMath.stepsToNextPoint(repo.carriedSteps(), settings.stepsPerPoint))
                    }
                }
                PointsContract.METHOD_SPEND_LEVELS -> {
                    val id = extras?.getString(PointsContract.EXTRA_REQUEST_ID)
                    val first = extras?.getInt(PointsContract.EXTRA_FIRST_LEVEL, 0) ?: 0
                    if (!PointsContract.validRequestId(id) || first !in 1..PointsContract.MAX_LEVEL) {
                        return result(PointsContract.BAD_REQUEST)
                    }
                    outcome(repo.spendLevels(caller.packageName, id!!, first, System.currentTimeMillis()))
                }
                PointsContract.METHOD_LOOKUP -> {
                    val id = extras?.getString(PointsContract.EXTRA_REQUEST_ID)
                    if (!PointsContract.validRequestId(id)) return result(PointsContract.BAD_REQUEST)
                    outcome(repo.lookupSpend(caller.packageName, id!!))
                }
                else -> result(PointsContract.UNKNOWN_METHOD)
            }
        } finally {
            Binder.restoreCallingIdentity(token)
        }
    }

    /** A fresh step reading before the balance is reported, so the steps just walked already count. */
    private fun refreshSteps(graph: Graph) {
        if (graph.stepCounter.available) graph.stepCounter.readNow(800)
        if (!StepService.running) StepService.start(graph.context) // allowed only in some cases; harmless otherwise
    }

    private fun outcome(o: Repository.SpendOutcome): Bundle {
        val code = when (o.status) {
            Repository.SpendStatus.OK -> PointsContract.OK
            Repository.SpendStatus.ALREADY_DONE -> PointsContract.ALREADY_DONE
            Repository.SpendStatus.NOT_ENOUGH_POINTS -> PointsContract.NOT_ENOUGH_POINTS
            Repository.SpendStatus.NOT_FOUND -> PointsContract.NOT_FOUND
        }
        return result(code).apply {
            putInt(PointsContract.KEY_BALANCE, o.balance)
            putInt(PointsContract.KEY_FIRST_LEVEL, o.firstLevel)
            putInt(PointsContract.KEY_LEVELS, o.levels)
        }
    }

    private fun result(code: String) = Bundle().apply {
        putInt(PointsContract.KEY_API, PointsContract.API_VERSION)
        putString(PointsContract.KEY_RESULT, code)
    }

    // No tables: only call() is offered.
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
