package ir.entekhabnik.mobile.ui

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private fun key(): SecretKey {
    val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    (ks.getKey("enik-ai", null) as? SecretKey)?.let { return it }
    return KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
        init(KeyGenParameterSpec.Builder("enik-ai", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes("GCM").setEncryptionPaddings("NoPadding").build())
        generateKey()
    }
}

fun saveAi(c: Context, url: String, token: String) {
    val x = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
    c.getSharedPreferences("enik-ai", 0).edit().putString("url", url.trim())
        .putString("t", Base64.encodeToString(x.iv + x.doFinal(token.trim().toByteArray()), Base64.NO_WRAP)).apply()
}

fun loadAi(c: Context): Pair<String, String> = try {
    val p = c.getSharedPreferences("enik-ai", 0)
    val b = Base64.decode(p.getString("t", "")!!, Base64.NO_WRAP)
    val x = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, 12)) }
    p.getString("url", "")!! to String(x.doFinal(b, 12, b.size - 12))
} catch (e: Exception) { "" to "" }

fun askAi(url: String, token: String, text: String, today: String, memory: JSONObject? = null): JSONObject = try {
    require(url.startsWith("https://"))
    val h = URL(url).openConnection() as HttpURLConnection
    h.requestMethod = "POST"; h.doOutput = true
    h.connectTimeout = 15000; h.readTimeout = 45000
    h.setRequestProperty("Authorization", "Bearer $token")
    h.setRequestProperty("Content-Type", "application/json")
    h.outputStream.use { it.write(JSONObject().put("text", text).put("today", today).apply { if (memory != null) put("memory", memory) }.toString().toByteArray()) }
    val s = if (h.responseCode < 400) h.inputStream else h.errorStream
    JSONObject(s.bufferedReader().use { it.readText() }).put("code", h.responseCode)
} catch (e: Exception) { JSONObject().put("error", "ارتباط برقرار نشد (اینترنت و آدرس را بررسی کن)") }

/** دریافت صدای MP3 (آرش) از مسیر /tts در همان Worker؛ باید روی رشتهٔ IO صدا زده شود. null = ناموفق */
fun fetchSpeech(url: String, token: String, text: String): ByteArray? = try {
    require(url.startsWith("https://"))
    val h = URL(url.trimEnd('/') + "/tts").openConnection() as HttpURLConnection
    h.requestMethod = "POST"; h.doOutput = true
    h.connectTimeout = 15000; h.readTimeout = 60000
    h.setRequestProperty("Authorization", "Bearer $token")
    h.setRequestProperty("Content-Type", "application/json")
    h.outputStream.use { it.write(JSONObject().put("text", text).toString().toByteArray()) }
    if (h.responseCode == 200 && (h.contentType ?: "").startsWith("audio")) h.inputStream.use { it.readBytes() } else null
} catch (e: Exception) { null }
