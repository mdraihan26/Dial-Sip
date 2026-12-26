package com.example.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.sip.SipAccountConfig
import com.example.sip.SipCodec
import com.example.sip.SipTransport
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed Android Keystore AES-256-GCM encrypted store for SIP credentials.
 * Excluded from Android Auto Backup and Device Transfer rules.
 */
class SecureCredentialStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveAccount(config: SipAccountConfig) {
        val codecsStr = config.enabledCodecs.joinToString(",") { it.name }
        prefs.edit()
            .putString(KEY_USERNAME, encrypt(config.username.trim()))
            .putString(KEY_PASSWORD, encrypt(config.password))
            .putString(KEY_AUTH_USER, encrypt(config.authUsername.trim()))
            .putString(KEY_DOMAIN, config.domain.trim())
            .putString(KEY_SERVER_HOST, config.serverHost.trim())
            .putString(KEY_PORT, config.port.trim())
            .putString(KEY_TRANSPORT, config.transport.name)
            .putString(KEY_DISPLAY_NAME, config.displayName.trim())
            .putInt(KEY_EXPIRY, config.registrationExpirySec.coerceIn(60, 3600))
            .putInt(KEY_KEEPALIVE, config.keepAliveIntervalSec.coerceIn(10, 60))
            .putString(KEY_CODECS, codecsStr)
            .putBoolean(KEY_AUTO_CODEC, config.autoCodecByNetwork)
            .putBoolean(KEY_LOW_BW, config.lowBandwidthMode)
            .putString(KEY_BALANCE_API_URL, encrypt(config.balanceApiUrl.trim()))
            .putString(KEY_CDR_API_URL, encrypt(config.cdrApiUrl.trim()))
            .putString(KEY_RECHARGE_URL, encrypt(config.rechargeUrl.trim()))
            .putString(KEY_BALANCE_CURRENCY, config.balanceCurrency.trim())
            .putFloat(KEY_RATE_PER_MIN, config.ratePerMinute.toFloat())
            .putString(KEY_INITIAL_BALANCE, config.initialBalanceText.trim())
            .putBoolean(KEY_IS_ACTIVE, config.isActiveAccount)
            .apply()
    }

    fun loadAccount(): SipAccountConfig {
        val transportName = prefs.getString(KEY_TRANSPORT, SipTransport.AUTO.name)
        val transport = SipTransport.entries.firstOrNull { it.name == transportName } ?: SipTransport.AUTO
        val codecs = prefs.getString(KEY_CODECS, null)
            ?.split(',')
            ?.mapNotNull { name -> SipCodec.entries.firstOrNull { it.name == name.trim() } }
            ?.takeIf { it.isNotEmpty() }
            ?: listOf(SipCodec.PCMU, SipCodec.PCMA)

        return SipAccountConfig(
            username = decrypt(prefs.getString(KEY_USERNAME, "").orEmpty()),
            password = decrypt(prefs.getString(KEY_PASSWORD, "").orEmpty()),
            authUsername = decrypt(prefs.getString(KEY_AUTH_USER, "").orEmpty()),
            domain = prefs.getString(KEY_DOMAIN, "").orEmpty(),
            serverHost = prefs.getString(KEY_SERVER_HOST, "").orEmpty(),
            port = prefs.getString(KEY_PORT, "5060").orEmpty().ifBlank { "5060" },
            transport = transport,
            displayName = prefs.getString(KEY_DISPLAY_NAME, "").orEmpty(),
            registrationExpirySec = prefs.getInt(KEY_EXPIRY, 120),
            keepAliveIntervalSec = prefs.getInt(KEY_KEEPALIVE, 25),
            enabledCodecs = codecs,
            autoCodecByNetwork = prefs.getBoolean(KEY_AUTO_CODEC, true),
            lowBandwidthMode = prefs.getBoolean(KEY_LOW_BW, true),
            balanceApiUrl = decrypt(prefs.getString(KEY_BALANCE_API_URL, "").orEmpty()),
            cdrApiUrl = decrypt(prefs.getString(KEY_CDR_API_URL, "").orEmpty()),
            rechargeUrl = decrypt(prefs.getString(KEY_RECHARGE_URL, "").orEmpty()),
            balanceCurrency = prefs.getString(KEY_BALANCE_CURRENCY, "৳").orEmpty().ifBlank { "৳" },
            ratePerMinute = prefs.getFloat(KEY_RATE_PER_MIN, 0.30f).toDouble().takeIf { it > 0.0 } ?: 0.30,
            initialBalanceText = prefs.getString(KEY_INITIAL_BALANCE, "").orEmpty(),
            isActiveAccount = prefs.getBoolean(KEY_IS_ACTIVE, true)
        )
    }

    fun clearAccount() {
        prefs.edit().clear().apply()
    }

    private fun getOrCreateKey(): SecretKey? {
        return runCatching {
            val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
            if (existing != null) return existing
            val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
            gen.init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            gen.generateKey()
        }.getOrNull()
    }

    private fun encrypt(plain: String): String {
        if (plain.isEmpty()) return ""
        val key = getOrCreateKey() ?: return ""
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
            val ctB64 = Base64.encodeToString(ct, Base64.NO_WRAP)
            "v1:$ivB64:$ctB64"
        }.getOrDefault("")
    }

    private fun decrypt(stored: String): String {
        if (stored.isEmpty() || !stored.startsWith("v1:")) return ""
        val key = getOrCreateKey() ?: return ""
        return runCatching {
            val parts = stored.split(":", limit = 3)
            if (parts.size != 3) return ""
            val iv = Base64.decode(parts[1], Base64.NO_WRAP)
            val ct = Base64.decode(parts[2], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        }.getOrDefault("")
    }

    companion object {
        private const val PREFS_NAME = "dial_sip_secure_creds"
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "dial_sip_master_key_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"

        private const val KEY_USERNAME = "username"
        private const val KEY_PASSWORD = "password"
        private const val KEY_AUTH_USER = "auth_user"
        private const val KEY_DOMAIN = "domain"
        private const val KEY_SERVER_HOST = "server_host"
        private const val KEY_PORT = "port"
        private const val KEY_TRANSPORT = "transport"
        private const val KEY_DISPLAY_NAME = "display_name"
        private const val KEY_EXPIRY = "expiry"
        private const val KEY_KEEPALIVE = "keepalive"
        private const val KEY_CODECS = "codecs"
        private const val KEY_AUTO_CODEC = "auto_codec"
        private const val KEY_LOW_BW = "low_bw"
        private const val KEY_BALANCE_API_URL = "balance_api_url"
        private const val KEY_CDR_API_URL = "cdr_api_url"
        private const val KEY_RECHARGE_URL = "recharge_url"
        private const val KEY_BALANCE_CURRENCY = "balance_currency"
        private const val KEY_RATE_PER_MIN = "rate_per_min"
        private const val KEY_INITIAL_BALANCE = "initial_balance"
        private const val KEY_IS_ACTIVE = "is_active"
    }
}
