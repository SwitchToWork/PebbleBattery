package com.pebble.battery

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Passphrase-protected backups. Layout: "PBBK1" + salt(16) + iv(12) + AES-256-GCM(gzip(data)).
 * The key comes from PBKDF2-HMAC-SHA256 with 120,000 rounds. The magic header is authenticated, so changing any byte makes open() fail.
 */
object BackupCrypto {
    private val MAGIC = "PBBK1".toByteArray()
    private const val ROUNDS = 120_000
    private const val MAX_OUT = 256 * 1024 * 1024

    private fun key(pass: CharArray, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(pass, salt, ROUNDS, 256)
        try { return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES") } finally { spec.clearPassword() }
    }

    fun seal(plain: ByteArray, pass: CharArray): ByteArray {
        val rnd = SecureRandom(); val salt = ByteArray(16).also { rnd.nextBytes(it) }; val iv = ByteArray(12).also { rnd.nextBytes(it) }
        val gz = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(plain) } }.toByteArray()
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, key(pass, salt), GCMParameterSpec(128, iv)); c.updateAAD(MAGIC)
        return MAGIC + salt + iv + c.doFinal(gz)
    }

    fun open(blob: ByteArray, pass: CharArray): ByteArray? = try {
        if (blob.size < MAGIC.size + 16 + 12 + 16 || !blob.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) null else {
            val salt = blob.copyOfRange(5, 21); val iv = blob.copyOfRange(21, 33)
            val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, key(pass, salt), GCMParameterSpec(128, iv)); c.updateAAD(MAGIC)
            val gz = c.doFinal(blob, 33, blob.size - 33)
            val out = ByteArrayOutputStream(); val buf = ByteArray(8192)
            GZIPInputStream(ByteArrayInputStream(gz)).use { i -> while (true) { val n = i.read(buf); if (n < 0) break; out.write(buf, 0, n); if (out.size() > MAX_OUT) return null } }
            out.toByteArray()
        }
    } catch (e: Exception) { null }
}
