package hu.ulpifex.setapont.client

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import java.security.MessageDigest
import java.util.Calendar
import java.util.UUID

// Sétappont client for the games (Mahjong Nagyi, NagyAnyaCsavar). Interface version 1.
//
// Copy this file UNCHANGED into the game as app/src/main/java/hu/ulpifex/setapont/client/SetapontClient.kt
// (it uses only the Android SDK). The game's AndroidManifest.xml also needs, for Android 11+:
//
//     <queries>
//         <package android:name="hu.ulpifex.setapont" />
//     </queries>
//
// All methods except isOpen/freeLeftToday/unlockedUpTo block (a few milliseconds, at most about a second, because
// Sétappont reads the step sensor before it reports the balance): call them off the main thread, for example in
// withContext(Dispatchers.IO). Full description: INTEGRACIO.md in the Sétappont repository (X1wer/Setapont).

/**
 * Talks to Sétappont's points provider. Before every call it checks that the installed "hu.ulpifex.setapont" is
 * really Sétappont: its signing certificate must be [RELEASE_CERT_SHA256] (or, only while the game itself is a
 * debug build, the development machine's debug certificate). Otherwise it answers [Result.NOT_INSTALLED].
 */
class SetapontClient(context: Context) {
    companion object {
        const val PACKAGE = "hu.ulpifex.setapont"
        const val AUTHORITY = "hu.ulpifex.setapont.points"
        const val API_VERSION = 1

        /** Sétappont's release signing certificate (SHA-256). */
        const val RELEASE_CERT_SHA256 = "97c630e1a245c6c5244cb21278edd528aba760f8af6a6a969a07dd987376a593"

        /** The development machine's Android debug certificate; trusted only when the game is a debug build. */
        const val DEBUG_CERT_SHA256 = "c22d23a3a273b737b51f98cf253488b9ad6edd3a19f9a6a53c30dc7cbfad067e"

    }

    enum class Result {
        /** Done: one point was spent, [Spend.levels] levels from [Spend.firstLevel] are open. */
        OK,

        /** This request id was already booked earlier (nothing was taken again); the levels are in the answer. */
        ALREADY_DONE,

        /** Not enough points; [Spend.balance] is the current balance. Nothing was taken. */
        NOT_ENOUGH_POINTS,

        /** lookup: no purchase with this request id. */
        NOT_FOUND,

        /** Sétappont refused the caller (wrong package or signing key). Nothing was taken. */
        NOT_ALLOWED,

        /** Sétappont is not installed (or is not the genuine one). Nothing was taken. */
        NOT_INSTALLED,

        /** The call failed on the way (for example Sétappont's process died): the outcome is unknown, use lookup. */
        UNAVAILABLE,

        /** Invalid request id or level. Nothing was taken. */
        BAD_REQUEST,
    }

    data class Status(val balance: Int, val levelsPerPoint: Int, val stepsPerPoint: Int, val stepsToNextPoint: Int)

    data class Spend(val result: Result, val balance: Int, val firstLevel: Int, val levels: Int) {
        val lastLevel get() = firstLevel + levels - 1
    }

    private val app = context.applicationContext
    private val debuggable = (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    /** True if the genuine Sétappont is installed. */
    fun isAvailable(): Boolean {
        val pm = app.packageManager
        @Suppress("DEPRECATION")
        val provider = pm.resolveContentProvider(AUTHORITY, 0) ?: return false
        if (provider.packageName != PACKAGE) return false
        return hasCert(pm, PACKAGE, RELEASE_CERT_SHA256) || (debuggable && hasCert(pm, PACKAGE, DEBUG_CERT_SHA256))
    }

    /** The balance and the rules, or null if Sétappont is not available. */
    fun status(): Status? {
        val (result, b) = call("status", Bundle())
        if (result != Result.OK || b == null) return null
        return Status(b.getInt("balance"), b.getInt("levelsPerPoint"), b.getInt("stepsPerPoint"), b.getInt("stepsToNextPoint"))
    }

    /**
     * Spends ONE point; Sétappont answers how many levels it opens (Status.levelsPerPoint, now 10) from [firstLevel].
     * Call only after the player said yes. [requestId] must be new for every purchase (8–64 characters of
     * A–Z a–z 0–9 _ -; a UUID is fine) and must be saved BEFORE the call: a repeated call with the same id is never
     * booked twice (answer ALREADY_DONE).
     */
    fun spendForLevels(requestId: String, firstLevel: Int): Spend {
        val (result, b) = call("spendLevels", Bundle().apply {
            putString("requestId", requestId)
            putInt("firstLevel", firstLevel)
        })
        return spend(result, b, firstLevel)
    }

    /** Whether a purchase with this [requestId] was booked (ALREADY_DONE, with its levels) or not (NOT_FOUND). */
    fun lookup(requestId: String): Spend {
        val (result, b) = call("lookup", Bundle().apply { putString("requestId", requestId) })
        return spend(result, b, 0)
    }

    /** Opens Sétappont (for example from a "collect points" button), or null if it is not installed. */
    fun openIntent(): Intent? = if (isAvailable()) app.packageManager.getLaunchIntentForPackage(PACKAGE) else null

    private fun spend(result: Result, b: Bundle?, firstLevel: Int) = Spend(
        result,
        b?.getInt("balance") ?: 0,
        b?.getInt("firstLevel", firstLevel) ?: firstLevel,
        b?.getInt("levels") ?: 0,
    )

    /**
     * Calls Sétappont through an UNSTABLE provider connection. ContentResolver.call() would hold a stable one, and if
     * Sétappont's process died during the call, Android would kill the game too ("depends on provider … in dying
     * proc"). With the unstable connection the game survives: the call fails with DeadObjectException (a
     * RemoteException), which is answered as UNAVAILABLE.
     */
    private fun call(method: String, extras: Bundle): Pair<Result, Bundle?> {
        if (!isAvailable()) return Result.NOT_INSTALLED to null
        val provider = try {
            app.contentResolver.acquireUnstableContentProviderClient(AUTHORITY)
        } catch (_: Exception) {
            null
        } ?: return Result.UNAVAILABLE to null
        val b = try {
            provider.call(method, null, extras)
        } catch (_: Exception) { // DeadObjectException / RemoteException: Sétappont's process died or hung up
            null
        } finally {
            provider.close() // API 24+ (the games' minSdk); replaces the deprecated release()
        } ?: return Result.UNAVAILABLE to null
        val result = runCatching { Result.valueOf(b.getString("result") ?: "") }.getOrDefault(Result.UNAVAILABLE)
        return result to b
    }

    @SuppressLint("PackageManagerGetSignatures") // the old API only before Android 9, with exactly one signer
    private fun hasCert(pm: PackageManager, pkg: String, sha256Hex: String): Boolean = try {
        val expected = ByteArray(32) { i -> sha256Hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pm.hasSigningCertificate(pkg, expected, PackageManager.CERT_INPUT_SHA256)
        } else {
            @Suppress("DEPRECATION")
            val signatures = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES).signatures
            signatures != null && signatures.size == 1 &&
                MessageDigest.getInstance("SHA-256").digest(signatures[0].toByteArray()).contentEquals(expected)
        }
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }
}

/**
 * The game's side of the rules, ready to use (optional, but both games should behave the same):
 * - the levels the player can already play stay open ([adoptOpenLevelsOnce]);
 * - every day [freePerDay] (2) new levels open for free, also WITHOUT Sétappont ([openFreeLevel]);
 * - beyond that, 1 point opens the next 10 levels ([buyLevels], only after the player said yes);
 * - an interrupted purchase is finished or forgotten at the next start ([recoverPending]), never booked twice.
 *
 * Its state lives in the game's own SharedPreferences file [prefsName]. It writes with commit() on purpose: the
 * purchase id must be on disk before Sétappont is called, or a crash right after could lose a paid purchase.
 */
@SuppressLint("ApplySharedPref")
class SetapontLevelGate(
    context: Context,
    private val client: SetapontClient = SetapontClient(context),
    private val freePerDay: Int = 2,
    prefsName: String = "setapont_gate",
    private val now: () -> Long = System::currentTimeMillis,
) {
    private companion object {
        const val UNLOCKED = "unlockedUpTo"
        const val FREE_DAY = "freeDay"
        const val FREE_USED = "freeUsed"
        const val PENDING_ID = "pendingId"
        const val ADOPTED = "adopted"
    }

    private val prefs = context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    /** The highest open level (at least 1). */
    val unlockedUpTo: Int get() = prefs.getInt(UNLOCKED, 1).coerceAtLeast(1)

    fun isOpen(level: Int) = level <= unlockedUpTo

    /**
     * Takes over the levels the player could already play BEFORE the points rules came: call it at every start
     * with that level (for example the saved current level); it works only the very first time, later calls change
     * nothing. (Were it applied every time, finishing a level would open the next one for free.)
     */
    fun adoptOpenLevelsOnce(highestOpen: Int) {
        if (prefs.getBoolean(ADOPTED, false)) return
        prefs.edit().putInt(UNLOCKED, maxOf(unlockedUpTo, highestOpen)).putBoolean(ADOPTED, true).commit()
    }

    /** Free new levels left today (local calendar day). */
    fun freeLeftToday(): Int = (freePerDay - usedToday()).coerceAtLeast(0)

    /** Opens the next locked level with today's free allowance. False if none is left today. */
    @Synchronized
    fun openFreeLevel(): Boolean {
        val used = usedToday()
        if (used >= freePerDay) return false
        prefs.edit().putInt(UNLOCKED, unlockedUpTo + 1).putInt(FREE_DAY, today()).putInt(FREE_USED, used + 1).commit()
        return true
    }

    /** True while an earlier purchase is not settled yet (no new purchase starts until it is). */
    val hasPendingPurchase: Boolean get() = prefs.getString(PENDING_ID, null) != null

    /**
     * After the player said yes: spends one point for the levels after [unlockedUpTo]. On OK / ALREADY_DONE the
     * levels are open when this returns. UNAVAILABLE: the outcome is unknown, the purchase stays pending and
     * [recoverPending] settles it later.
     *
     * If an earlier purchase is still pending, it is settled first and NO new purchase starts unless it certainly
     * was not booked: ALREADY_DONE means its levels are open now; NOT_INSTALLED / NOT_ALLOWED / UNAVAILABLE mean
     * "Sétappont cannot tell now" – show "Try again a little later" ([hasPendingPurchase] stays true).
     */
    @Synchronized
    fun buyLevels(): SetapontClient.Spend {
        val earlier = recoverPending()
        if (earlier != null && earlier.result != SetapontClient.Result.NOT_FOUND) return earlier
        val first = unlockedUpTo + 1
        val id = UUID.randomUUID().toString()
        prefs.edit().putString(PENDING_ID, id).commit() // saved before the call: a crash cannot lose the purchase
        val r = client.spendForLevels(id, first)
        when (r.result) {
            SetapontClient.Result.OK, SetapontClient.Result.ALREADY_DONE -> open(r)
            SetapontClient.Result.UNAVAILABLE -> Unit // unknown outcome: keep it pending
            // A direct answer that nothing was booked (no points, Sétappont missing or refusing, bad request).
            else -> prefs.edit().remove(PENDING_ID).commit()
        }
        return r
    }

    /**
     * Call at the start (off the main thread): settles a purchase interrupted by a crash or a lost connection.
     * Only a definite answer changes anything: ALREADY_DONE opens its levels, NOT_FOUND (never booked) forgets it.
     * Anything else (Sétappont being updated, not reachable, refusing for now) keeps it for the next try, because the
     * point may already be spent.
     */
    @Synchronized
    fun recoverPending(): SetapontClient.Spend? {
        val id = prefs.getString(PENDING_ID, null) ?: return null
        val r = client.lookup(id)
        when (r.result) {
            SetapontClient.Result.OK, SetapontClient.Result.ALREADY_DONE -> open(r)
            SetapontClient.Result.NOT_FOUND -> prefs.edit().remove(PENDING_ID).commit()
            else -> Unit // NOT_INSTALLED, NOT_ALLOWED, UNAVAILABLE, BAD_REQUEST: keep it pending
        }
        return r
    }

    private fun open(r: SetapontClient.Spend) {
        prefs.edit().putInt(UNLOCKED, maxOf(unlockedUpTo, r.lastLevel)).remove(PENDING_ID).commit()
    }

    private fun usedToday(): Int = if (prefs.getInt(FREE_DAY, 0) == today()) prefs.getInt(FREE_USED, 0) else 0

    private fun today(): Int {
        val c = Calendar.getInstance().apply { timeInMillis = now() }
        return c.get(Calendar.YEAR) * 10_000 + (c.get(Calendar.MONTH) + 1) * 100 + c.get(Calendar.DAY_OF_MONTH)
    }
}
