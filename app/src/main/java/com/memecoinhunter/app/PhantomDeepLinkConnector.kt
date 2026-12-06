package com.memecoinhunter.app

import android.net.Uri
import com.iwebpp.crypto.TweetNaclFast
import org.json.JSONObject
import java.math.BigInteger
import java.util.Arrays

/**
 * Read-only Phantom deeplink handshake.
 *
 * The ephemeral DApp encryption key exists only in memory and is discarded after
 * the connect response is authenticated. Wallet signing and transaction methods
 * are intentionally not implemented here.
 */
internal object PhantomDeepLinkConnector {
    private const val REDIRECT_URI = "dexgemtrader://phantom/connect"
    private const val APP_URL = "https://github.com/davoddaviran-ops/DEX-GEM-TRADER"
    private const val CONNECT_URL = "https://phantom.app/ul/v1/connect"
    private val alphabet = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
    private val alphabetIndex = IntArray(128) { -1 }.also { table ->
        alphabet.forEachIndexed { index, char -> table[char.code] = index }
    }

    @Volatile
    private var pendingKeyPair: TweetNaclFast.Box.KeyPair? = null

    data class ConnectResult(val publicAddress: String)

    @Synchronized
    fun createConnectUri(): Uri {
        pendingKeyPair?.let { Arrays.fill(it.secretKey, 0) }
        val keyPair = TweetNaclFast.Box.keyPair()
        pendingKeyPair = keyPair
        return Uri.parse(CONNECT_URL).buildUpon()
            .appendQueryParameter("app_url", APP_URL)
            .appendQueryParameter("dapp_encryption_public_key", encodeBase58(keyPair.publicKey))
            .appendQueryParameter("redirect_link", REDIRECT_URI)
            .appendQueryParameter("cluster", "mainnet-beta")
            .build()
    }

    @Synchronized
    fun consumeCallback(uri: Uri): ConnectResult {
        require(uri.scheme == "dexgemtrader" && uri.host == "phantom" && uri.path == "/connect") {
            "لینک بازگشت Phantom معتبر نیست."
        }
        val errorCode = uri.getQueryParameter("errorCode")
        if (!errorCode.isNullOrBlank()) {
            val message = uri.getQueryParameter("errorMessage")?.take(160)
            clearPendingKey()
            throw IllegalStateException(message ?: "درخواست اتصال در Phantom رد شد.")
        }

        val keyPair = pendingKeyPair ?: throw IllegalStateException(
            "درخواست اتصال منقضی شده است؛ دوباره اتصال Phantom را انتخاب کن."
        )
        try {
            val phantomPublicKey = decodeBase58(
                uri.getQueryParameter("phantom_encryption_public_key")
                    ?: throw IllegalArgumentException("کلید پاسخ Phantom موجود نیست.")
            )
            val nonce = decodeBase58(
                uri.getQueryParameter("nonce")
                    ?: throw IllegalArgumentException("Nonce پاسخ Phantom موجود نیست.")
            )
            val encryptedData = decodeBase58(
                uri.getQueryParameter("data")
                    ?: throw IllegalArgumentException("پاسخ رمزنگاری‌شده Phantom موجود نیست.")
            )
            require(phantomPublicKey.size == TweetNaclFast.Box.publicKeyLength) {
                "طول کلید رمزنگاری Phantom نامعتبر است."
            }
            require(nonce.size == TweetNaclFast.Box.nonceLength) {
                "Nonce پاسخ Phantom نامعتبر است."
            }
            require(encryptedData.size >= TweetNaclFast.Box.overheadLength) {
                "پاسخ رمزنگاری‌شده Phantom ناقص است."
            }

            val plaintext = TweetNaclFast.Box(phantomPublicKey, keyPair.secretKey)
                .open(encryptedData, nonce)
                ?: throw SecurityException("اعتبارسنجی رمزنگاری پاسخ Phantom ناموفق بود.")
            val payload = try {
                JSONObject(String(plaintext, Charsets.UTF_8))
            } finally {
                Arrays.fill(plaintext, 0)
            }

            val address = payload.getString("public_key")
            val session = payload.getString("session")
            require(decodeBase58(address).size == 32) {
                "آدرس عمومی برگشتی Phantom معتبر نیست."
            }
            require(session.isNotBlank()) { "نشست اتصال Phantom معتبر نیست." }

            return ConnectResult(address)
        } finally {
            clearPendingKey()
        }
    }

    @Synchronized
    fun clearPendingKey() {
        pendingKeyPair?.let { Arrays.fill(it.secretKey, 0) }
        pendingKeyPair = null
    }

    private fun decodeBase58(input: String): ByteArray {
        require(input.isNotEmpty()) { "Base58 value is empty." }
        var number = BigInteger.ZERO
        input.forEach { char ->
            require(char.code < alphabetIndex.size && alphabetIndex[char.code] >= 0) {
                "Invalid Base58 character."
            }
            number = number.multiply(BigInteger.valueOf(58L))
                .add(BigInteger.valueOf(alphabetIndex[char.code].toLong()))
        }
        val leadingZeros = input.takeWhile { it == '1' }.length
        var magnitude = number.toByteArray()
        if (magnitude.isNotEmpty() && magnitude[0] == 0.toByte()) {
            magnitude = magnitude.copyOfRange(1, magnitude.size)
        }
        return ByteArray(leadingZeros) + magnitude
    }

    private fun encodeBase58(input: ByteArray): String {
        if (input.isEmpty()) return ""
        val leadingZeros = input.takeWhile { it == 0.toByte() }.size
        var number = BigInteger(1, input)
        val base = BigInteger.valueOf(58L)
        val encoded = StringBuilder()
        while (number > BigInteger.ZERO) {
            val division = number.divideAndRemainder(base)
            encoded.append(alphabet[division[1].toInt()])
            number = division[0]
        }
        repeat(leadingZeros) { encoded.append('1') }
        return encoded.reverse().toString()
    }
}
