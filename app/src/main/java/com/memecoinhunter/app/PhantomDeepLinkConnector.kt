package com.memecoinhunter.app

import android.content.Context
import android.net.Uri
import com.iwebpp.crypto.TweetNaclFast
import org.json.JSONObject
import java.math.BigInteger
import java.util.Arrays

/**
 * Phantom mobile deeplink connect + signTransaction protocol.
 * Wallet private keys are never requested, read, or stored by this app.
 */
internal object PhantomDeepLinkConnector {
    private const val CONNECT_REDIRECT_URI = "dexgemtrader://phantom/connect"
    private const val SIGN_REDIRECT_URI = "dexgemtrader://trade/signed"
    private const val APP_URL = "https://github.com/davoddaviran-ops/DEX-GEM-TRADER"
    private const val CONNECT_URL = "https://phantom.com/ul/v1/connect"
    private const val SIGN_TRANSACTION_URL = "https://phantom.com/ul/v1/signTransaction"
    private val alphabet = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
    private val alphabetIndex = IntArray(128) { -1 }.also { table ->
        alphabet.forEachIndexed { index, char -> table[char.code] = index }
    }

    @Volatile
    private var pendingKeyPair: TweetNaclFast.Box.KeyPair? = null

    data class ConnectResult(val publicAddress: String)
    data class SignedTransactionResult(val transactionBase58: String)

    @Synchronized
    fun createConnectUri(): Uri {
        pendingKeyPair?.let { Arrays.fill(it.secretKey, 0) }
        val keyPair = TweetNaclFast.Box.keyPair()
        pendingKeyPair = keyPair
        return Uri.parse(CONNECT_URL).buildUpon()
            .appendQueryParameter("app_url", APP_URL)
            .appendQueryParameter("dapp_encryption_public_key", encodeBase58(keyPair.publicKey))
            .appendQueryParameter("redirect_link", CONNECT_REDIRECT_URI)
            .appendQueryParameter("cluster", "mainnet-beta")
            .build()
    }

    @Synchronized
    fun consumeCallback(context: Context, uri: Uri): ConnectResult {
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
            try {
                val payload = JSONObject(String(plaintext, Charsets.UTF_8))
                val address = payload.getString("public_key")
                val session = payload.getString("session")
                require(decodeBase58(address).size == 32) {
                    "آدرس عمومی برگشتی Phantom معتبر نیست."
                }
                require(session.isNotBlank()) { "نشست اتصال Phantom معتبر نیست." }

                PhantomSessionStore(context).save(
                    PhantomSessionStore.Record(
                        publicAddress = address,
                        session = session,
                        dappPublicKey = keyPair.publicKey.copyOf(),
                        dappSecretKey = keyPair.secretKey.copyOf(),
                        phantomPublicKey = phantomPublicKey.copyOf()
                    )
                )
                return ConnectResult(address)
            } finally {
                Arrays.fill(plaintext, 0)
            }
        } finally {
            clearPendingKey()
        }
    }

    fun createSignTransactionUri(context: Context, transactionBase58: String): Uri {
        val transactionBytes = decodeBase58(transactionBase58)
        require(transactionBytes.size in 65..1232) { "تراکنش unsigned از نظر اندازه معتبر نیست." }
        val record = PhantomSessionStore(context).load()
            ?: throw IllegalStateException("نشست امن Phantom موجود نیست؛ ابتدا کیف پول را متصل کن.")
        val nonce = TweetNaclFast.makeBoxNonce()
        try {
            val payload = JSONObject()
                .put("transaction", transactionBase58)
                .put("session", record.session)
                .toString()
                .toByteArray(Charsets.UTF_8)
            val encrypted = try {
                TweetNaclFast.Box(record.phantomPublicKey, record.dappSecretKey)
                    .box(payload, nonce)
            } finally {
                Arrays.fill(payload, 0)
            }
            return Uri.parse(SIGN_TRANSACTION_URL).buildUpon()
                .appendQueryParameter("dapp_encryption_public_key", encodeBase58(record.dappPublicKey))
                .appendQueryParameter("nonce", encodeBase58(nonce))
                .appendQueryParameter("redirect_link", SIGN_REDIRECT_URI)
                .appendQueryParameter("payload", encodeBase58(encrypted))
                .build()
        } finally {
            Arrays.fill(record.dappSecretKey, 0)
            Arrays.fill(nonce, 0)
        }
    }

    fun consumeSignTransactionCallback(context: Context, uri: Uri): SignedTransactionResult {
        require(uri.scheme == "dexgemtrader" && uri.host == "trade" && uri.path == "/signed") {
            "لینک بازگشت امضای Phantom معتبر نیست."
        }
        val errorCode = uri.getQueryParameter("errorCode")
        if (!errorCode.isNullOrBlank()) {
            throw IllegalStateException(
                uri.getQueryParameter("errorMessage")?.take(160)
                    ?: "امضای تراکنش در Phantom رد شد."
            )
        }
        val record = PhantomSessionStore(context).load()
            ?: throw IllegalStateException("نشست امن Phantom موجود نیست؛ دوباره متصل شو.")
        try {
            val nonce = decodeBase58(
                uri.getQueryParameter("nonce")
                    ?: throw IllegalArgumentException("Nonce پاسخ امضا موجود نیست.")
            )
            val encrypted = decodeBase58(
                uri.getQueryParameter("data")
                    ?: throw IllegalArgumentException("پاسخ امضای Phantom موجود نیست.")
            )
            require(nonce.size == TweetNaclFast.Box.nonceLength)
            require(encrypted.size >= TweetNaclFast.Box.overheadLength)
            val plaintext = TweetNaclFast.Box(record.phantomPublicKey, record.dappSecretKey)
                .open(encrypted, nonce)
                ?: throw SecurityException("پاسخ امضای Phantom قابل اعتبارسنجی نیست.")
            try {
                val signedTransaction = JSONObject(String(plaintext, Charsets.UTF_8))
                    .getString("transaction")
                val signedBytes = decodeBase58(signedTransaction)
                require(signedBytes.size in 65..1232) {
                    "تراکنش امضاشده از نظر اندازه معتبر نیست."
                }
                return SignedTransactionResult(signedTransaction)
            } finally {
                Arrays.fill(plaintext, 0)
            }
        } finally {
            Arrays.fill(record.dappSecretKey, 0)
        }
    }


    /**
     * Fail-closed integrity check: Phantom must return the exact message that was
     * shown for signing, with the connected wallet as the first required signer.
     */
    fun verifySignedTransaction(
        unsignedTransactionBase58: String,
        signedTransactionBase58: String,
        expectedWalletAddress: String
    ) {
        val unsignedBytes = decodeBase58(unsignedTransactionBase58)
        val signedBytes = decodeBase58(signedTransactionBase58)
        val unsignedLayout = parseSerializedTransaction(unsignedBytes)
        val signedLayout = parseSerializedTransaction(signedBytes)
        require(unsignedLayout.signatureCount == signedLayout.signatureCount) {
            "تعداد امضاهای تراکنش پس از امضا تغییر کرده است."
        }
        require(Arrays.equals(unsignedLayout.message, signedLayout.message)) {
            "محتوای تراکنش پس از نمایش به Phantom تغییر کرده است؛ ارسال مسدود شد."
        }
        require(signedLayout.signatures.any { signature -> signature.any { it != 0.toByte() } }) {
            "امضای معتبر در تراکنش برگشتی پیدا نشد."
        }
        require(signedLayout.firstSigner == expectedWalletAddress) {
            "امضاکنندهٔ اصلی تراکنش با کیف پول متصل مطابقت ندارد."
        }
    }

    fun primarySignatureBase58(signedTransactionBase58: String): String {
        val layout = parseSerializedTransaction(decodeBase58(signedTransactionBase58))
        val signature = layout.signatures.first()
        require(signature.any { it != 0.toByte() }) {
            "امضای اصلی تراکنش خالی است."
        }
        return encodeBase58(signature)
    }

    private data class SerializedTransactionLayout(
        val signatureCount: Int,
        val signatures: List<ByteArray>,
        val message: ByteArray,
        val firstSigner: String
    )

    private fun parseSerializedTransaction(bytes: ByteArray): SerializedTransactionLayout {
        require(bytes.size in 65..1232) { "اندازهٔ تراکنش سولانا نامعتبر است." }
        val (signatureCount, signatureCountBytes) = readShortVec(bytes, 0)
        require(signatureCount in 1..64) { "تعداد امضاهای تراکنش نامعتبر است." }
        val messageOffset = signatureCountBytes + signatureCount * 64
        require(messageOffset < bytes.size) { "بخش پیام تراکنش ناقص است." }
        val signatures = (0 until signatureCount).map { index ->
            bytes.copyOfRange(signatureCountBytes + index * 64, signatureCountBytes + (index + 1) * 64)
        }
        val message = bytes.copyOfRange(messageOffset, bytes.size)
        var cursor = if ((message[0].toInt() and 0x80) != 0) 1 else 0
        require(message.size >= cursor + 3) { "Header پیام تراکنش ناقص است." }
        val requiredSignatures = message[cursor].toInt() and 0xff
        require(requiredSignatures == signatureCount) {
            "تعداد امضاها با Header پیام تراکنش مطابقت ندارد."
        }
        cursor += 3
        val (accountCount, accountCountBytes) = readShortVec(message, cursor)
        cursor += accountCountBytes
        require(accountCount in 1..256 && cursor + accountCount * 32 <= message.size) {
            "فهرست حساب‌های تراکنش نامعتبر است."
        }
        val firstSigner = encodeBase58(message.copyOfRange(cursor, cursor + 32))
        return SerializedTransactionLayout(signatureCount, signatures, message, firstSigner)
    }

    private fun readShortVec(bytes: ByteArray, start: Int): Pair<Int, Int> {
        var value = 0
        var shift = 0
        var cursor = start
        while (cursor < bytes.size && shift <= 14) {
            val current = bytes[cursor].toInt() and 0xff
            value = value or ((current and 0x7f) shl shift)
            cursor++
            if ((current and 0x80) == 0) return value to (cursor - start)
            shift += 7
        }
        throw IllegalArgumentException("Compact length در تراکنش نامعتبر است.")
    }

    fun clearSession(context: Context) {
        PhantomSessionStore(context).clear()
    }

    @Synchronized
    fun clearPendingKey() {
        pendingKeyPair?.let { Arrays.fill(it.secretKey, 0) }
        pendingKeyPair = null
    }

    internal fun decodeBase58(input: String): ByteArray {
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

    internal fun encodeBase58(input: ByteArray): String {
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
