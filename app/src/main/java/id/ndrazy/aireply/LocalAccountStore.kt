package id.ndrazy.aireply

import android.content.Context
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Akun lokal perangkat, tidak tersinkron ke cloud/perangkat lain. */
object LocalAccountStore {
    private const val FILE = "ndrazy_local_account"
    private const val USER = "username"
    private const val SALT = "salt"
    private const val HASH = "password_hash"
    private const val SESSION = "session"
    fun hasAccount(c: Context) = c.getSharedPreferences(FILE, 0).contains(HASH)
    fun isSignedIn(c: Context) = c.getSharedPreferences(FILE, 0).getBoolean(SESSION, false)
    fun username(c: Context) = c.getSharedPreferences(FILE, 0).getString(USER, "Pengguna") ?: "Pengguna"
    fun register(c: Context, user: String, pass: String): Boolean {
        if (user.trim().length < 3 || pass.length < 6 || hasAccount(c)) return false
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = derive(pass, salt)
        c.getSharedPreferences(FILE, 0).edit().putString(USER, user.trim())
            .putString(SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString(HASH, Base64.encodeToString(hash, Base64.NO_WRAP)).putBoolean(SESSION, true).apply()
        return true
    }
    fun login(c: Context, pass: String): Boolean {
        val p = c.getSharedPreferences(FILE, 0)
        val salt = try { Base64.decode(p.getString(SALT, ""), Base64.NO_WRAP) } catch (_: Exception) { return false }
        val expected = try { Base64.decode(p.getString(HASH, ""), Base64.NO_WRAP) } catch (_: Exception) { return false }
        val ok = MessageDigest.isEqual(expected, derive(pass, salt))
        if (ok) p.edit().putBoolean(SESSION, true).apply()
        return ok
    }
    fun signOut(c: Context) { c.getSharedPreferences(FILE, 0).edit().putBoolean(SESSION, false).apply() }
    private fun derive(pass: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pass.toCharArray(), salt, 120000, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }
}
