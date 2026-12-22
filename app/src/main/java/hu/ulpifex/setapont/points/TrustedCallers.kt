package hu.ulpifex.setapont.points

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest

/**
 * The apps that may use the points: a fixed list of package name + signing certificate SHA-256 pairs. The three
 * apps are signed with different keys, so Android's "signature" permissions cannot be used; instead the provider
 * looks up the calling app from Binder.getCallingUid() and checks its certificate itself.
 */
object TrustedCallers {
    data class Caller(val packageName: String, val certSha256: String, val name: String)

    /** The Android debug key of the development machine (its fingerprint is public, the key is not). */
    const val DEBUG_CERT_SHA256 = "c22d23a3a273b737b51f98cf253488b9ad6edd3a19f9a6a53c30dc7cbfad067e"

    val RELEASE = listOf(
        Caller("hu.ulpifex.mahjong", "15e79b9b2b9633c9d75a226d03edb489d3f013df3410df58d45aba2616a07dde", "Mahjong Nagyi"),
        Caller("hu.ulpifex.nagyanyacsavar", "7c2d5cd3f7d736a05a55eb1ee14d0d503c72d091bada15b29ac92272638633fe", "NagyAnyaCsavar"),
    )

    /** Accepted only while Sétappont itself is a debug build: debug builds of the games and the test client. */
    val DEBUG_ONLY = listOf(
        Caller("hu.ulpifex.mahjong", DEBUG_CERT_SHA256, "Mahjong Nagyi"),
        Caller("hu.ulpifex.nagyanyacsavar", DEBUG_CERT_SHA256, "NagyAnyaCsavar"),
        Caller("hu.ulpifex.setapont.probe", DEBUG_CERT_SHA256, "Sétappont próba"),
    )

    fun allowed(debuggable: Boolean) = if (debuggable) RELEASE + DEBUG_ONLY else RELEASE

    /** The trusted app behind [uid], or null if the caller is not on the list (or is signed with another key). */
    fun identify(context: Context, uid: Int, debuggable: Boolean): Caller? {
        val pm = context.packageManager
        val packages = pm.getPackagesForUid(uid) ?: return null
        val allowed = allowed(debuggable)
        for (pkg in packages) {
            for (caller in allowed) {
                if (caller.packageName == pkg && Signatures.hasCert(pm, pkg, caller.certSha256)) return caller
            }
        }
        return null
    }

    /** The display name of a game for the points history. */
    fun nameOf(packageName: String?): String? = RELEASE.firstOrNull { it.packageName == packageName }?.name
        ?: DEBUG_ONLY.firstOrNull { it.packageName == packageName }?.name
}

object Signatures {
    /** True if [packageName] is signed with the certificate whose SHA-256 is [sha256Hex]. */
    @SuppressLint("PackageManagerGetSignatures") // the old API is only used before Android 9, with exactly one signer
    fun hasCert(pm: PackageManager, packageName: String, sha256Hex: String): Boolean = try {
        val expected = hexToBytes(sha256Hex)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pm.hasSigningCertificate(packageName, expected, PackageManager.CERT_INPUT_SHA256)
        } else {
            @Suppress("DEPRECATION")
            val signatures = pm.getPackageInfo(packageName, PackageManager.GET_SIGNATURES).signatures
            signatures != null && signatures.size == 1 &&
                MessageDigest.getInstance("SHA-256").digest(signatures[0].toByteArray()).contentEquals(expected)
        }
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    fun hexToBytes(hex: String): ByteArray {
        require(hex.length == 64) { "SHA-256 must be 64 hex digits" }
        return ByteArray(32) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }
}
