package me.paluello.jade.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Secrets (the Jellyfin session, the Jade-Server link) encrypted with a key kept in the Android Keystore.
 * Unreadable data counts as "nothing saved": the person lands on the login screen instead of an error.
 */
class SecretStore(context: Context) {
    private val prefs = context.getSharedPreferences("jade.secrets", Context.MODE_PRIVATE)

    fun read(key: String): String? = runCatching {
        val stored = prefs.getString(key, null) ?: return null
        val bytes = Base64.decode(stored, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
    }.getOrNull()

    fun write(key: String, value: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val sealed = cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        prefs.edit().putString(key, Base64.encodeToString(sealed, Base64.NO_WRAP)).apply()
    }

    fun delete(key: String) { prefs.edit().remove(key).apply() }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val ALIAS = "jade.secrets"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}

/** Small settings kept between launches. */
class Settings(context: Context) {
    val prefs: SharedPreferences = context.getSharedPreferences("jade.settings", Context.MODE_PRIVATE)

    val deviceId: String
        get() = prefs.getString("deviceId", null) ?: UUID.randomUUID().toString().also { prefs.edit().putString("deviceId", it).apply() }

    var lastServer: String
        get() = prefs.getString("lastServer", "") ?: ""
        set(value) = prefs.edit().putString("lastServer", value).apply()

    var lastUser: String
        get() = prefs.getString("lastUser", "") ?: ""
        set(value) = prefs.edit().putString("lastUser", value).apply()

    var shuffle: String
        get() = prefs.getString("shuffle", "off") ?: "off"
        set(value) = prefs.edit().putString("shuffle", value).apply()

    var repeat: String
        get() = prefs.getString("repeat", "off") ?: "off"
        set(value) = prefs.edit().putString("repeat", value).apply()

    var recentSearches: List<String>
        get() = (prefs.getString("recentSearches", "") ?: "").split("\n").filter { it.isNotEmpty() }
        set(value) = prefs.edit().putString("recentSearches", value.joinToString("\n")).apply()

    var responsibleUseSeen: Boolean
        get() = prefs.getBoolean("responsibleUseSeen", false)
        set(value) = prefs.edit().putBoolean("responsibleUseSeen", value).apply()
}
