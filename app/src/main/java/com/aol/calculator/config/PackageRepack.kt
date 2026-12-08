package com.aol.calculator.config

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.android.apksig.ApkSigner
import com.aol.calculator.BuildConfig
import com.aol.calculator.CrashLogger
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.BasicConstraints
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.KeyUsage
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.File
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.util.Date
import java.util.zip.Adler32

data class RepackReport(
    val oldPackage: String,
    val newPackage: String,
    val apk: File,
    val manifestHits: Int,
    val arscHits: Int,
    val dexPatched: Int,
    val dexSkipped: Int,
    val certSubject: String
)

object PackageRepack {

    private const val OUT_UNSIGNED = "repack_unsigned.apk"
    private const val OUT_SIGNED = "repack_signed.apk"
    private const val STAGED_NAME = "base.apk"
    private const val DEX_STRING_IDS_SIZE = 0x38
    private const val DEX_STRING_IDS_OFF = 0x3c
    private const val DEX_CHECKSUM_OFF = 8
    private const val DEX_SIGNATURE_OFF = 12
    private const val DEX_BODY_OFF = 32
    private val SIGNATURE_SUFFIXES = listOf(".RSA", ".DSA", ".EC", ".SF", ".MF")
    private const val RES_TABLE_TYPE = 0x0002
    private const val RES_STRING_POOL_TYPE = 0x0001
    private const val RES_TABLE_PACKAGE = 0x0200
    private const val MAX_PACKAGE_LENGTH = 128

    fun currentPackage(ctx: Context): String = ctx.packageName

    fun canRepack(ctx: Context): Boolean {
        val info = ctx.applicationInfo
        val splits = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) info.splitSourceDirs else null
        return splits.isNullOrEmpty() && sourceApk(ctx) != null
    }

    fun canInstall(ctx: Context): Boolean =
        ctx.packageManager.canRequestPackageInstalls()

    fun requestInstallPermission(ctx: Context) {
        ctx.startActivity(
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${ctx.packageName}")
            )
        )
    }

    fun suggestPackage(ctx: Context): String {
        val current = currentPackage(ctx)
        val rnd = SecureRandom()
        val dot = current.lastIndexOf('.')
        if (dot <= 0 || dot >= current.length - 1) return shuffleLetters(current, rnd)
        return current.substring(0, dot + 1) + randomLetters(current.length - dot - 1, rnd)
    }

    private fun randomLetters(count: Int, rnd: SecureRandom): String =
        buildString(count) { repeat(count) { append('a' + rnd.nextInt(26)) } }

    private fun shuffleLetters(s: String, rnd: SecureRandom): String =
        buildString(s.length) { s.forEach { append(if (it.isLetter()) 'a' + rnd.nextInt(26) else it) } }

    private fun sourceApk(ctx: Context): File? =
        ctx.applicationInfo.sourceDir?.let { File(it) }?.takeIf { it.isFile }

    private fun validName(name: String): Boolean =
        name.matches(Regex("[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+"))

    fun describe(e: Throwable): String {
        val sb = StringBuilder(e.javaClass.simpleName).append(": ").append(e.message)
        var cause = e.cause
        var depth = 0
        while (cause != null && depth < 6) {
            sb.append("  <= ").append(cause.javaClass.simpleName).append(": ").append(cause.message)
            cause = cause.cause
            depth++
        }
        return sb.toString()
    }

    private fun isInstalled(ctx: Context, pkg: String): Boolean = try {
        ctx.packageManager.getPackageInfo(pkg, 0); true
    } catch (e: Exception) {
        false
    }

    fun repack(ctx: Context, newPackage: String): RepackReport {
        val old = currentPackage(ctx)
        val src = sourceApk(ctx) ?: throw IllegalStateException("Quell-APK nicht lesbar")
        require(old != newPackage) { "Der Name ist bereits der aktuelle" }
        require(newPackage.length <= MAX_PACKAGE_LENGTH) {
            "Hoechstens $MAX_PACKAGE_LENGTH Zeichen"
        }
        require(validName(newPackage)) { "Unzulässiger Paketname" }
        if (isInstalled(ctx, newPackage)) {
            throw IllegalStateException("$newPackage ist bereits installiert")
        }
        CrashLogger.event(ctx, "Repack: $old -> $newPackage")
        val unsigned = File(ctx.cacheDir, OUT_UNSIGNED)
        val counts = rewriteZip(src, unsigned, old, newPackage)
        val signed = File(ctx.cacheDir, OUT_SIGNED)
        sign(ctx, unsigned, signed)
        unsigned.delete()
        return RepackReport(
            oldPackage = old,
            newPackage = newPackage,
            apk = signed,
            manifestHits = counts[0],
            arscHits = counts[1],
            dexPatched = counts[2],
            dexSkipped = counts[3],
            certSubject = signerCert(ctx).subjectX500Principal.name
        )
    }

    fun stageInstall(ctx: Context): Int {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(
            PackageInstaller.SessionParams.MODE_FULL_INSTALL
        ).apply {
            setSize(apkLength(ctx))
        }
        val id = installer.createSession(params)
        val session = installer.openSession(id)
        try {
            session.openWrite(STAGED_NAME, 0, -1).use { out ->
                signedApk(ctx).inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
        } finally {
            session.close()
        }
        return id
    }

    fun commitStaged(ctx: Context, sessionId: Int) {
        val session = ctx.packageManager.packageInstaller.openSession(sessionId)
        try {
            session.commit(statusCallback(ctx, sessionId).intentSender)
        } finally {
            session.close()
            if (!BuildConfig.DEBUG) signedApk(ctx).delete()
        }
    }

    private fun signedApk(ctx: Context): File = File(ctx.cacheDir, OUT_SIGNED)

    private fun apkLength(ctx: Context): Long = signedApk(ctx).length()

    private fun statusCallback(ctx: Context, requestCode: Int): PendingIntent {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_MUTABLE
        } else {
            0
        }
        return PendingIntent.getBroadcast(
            ctx, requestCode,
            Intent(AppIdentity.actionRepackStatus(ctx.packageName)).setPackage(ctx.packageName),
            flags
        )
    }

    private fun rewriteZip(src: File, dst: File, old: String, neu: String): IntArray {
        val u8old = old.toByteArray(Charsets.UTF_8)
        val u8new = neu.toByteArray(Charsets.UTF_8)
        var manifest = 0
        var arsc = 0
        var dexPatched = 0
        var dexSkipped = 0
        ZipRewriter.rewrite(src, dst) { item ->
            val entry = String(item.name, Charsets.UTF_8)
            if (isSignatureEntry(entry)) return@rewrite ByteArray(0)
            val data = item.data
            when {
                entry == "AndroidManifest.xml" -> {
                    val result = AxmlPatcher.patch(data, old, neu)
                    if (result != null) {
                        manifest += result.hits
                        result.xml
                    } else {
                        var n = replaceAll(data, utf16(old), utf16(neu))
                        n += replaceAll(data, u8old, u8new)
                        manifest += n
                        data
                    }
                }
                entry == "resources.arsc" -> {
                    arsc += patchArscName(data, neu)
                    data
                }
                entry.endsWith(".dex") -> {
                    if (u8old.size == u8new.size) {
                        when (val n = patchDex(data, u8old, u8new)) {
                            0 -> Unit
                            -1 -> dexSkipped += countMatches(data, u8old)
                            else -> dexPatched += n
                        }
                    } else {
                        dexSkipped += countMatches(data, u8old)
                    }
                    data
                }
                else -> data
            }
        }
        return intArrayOf(manifest, arsc, dexPatched, dexSkipped)
    }

    private fun patchArscName(buf: ByteArray, newPackage: String): Int {
        val body = newPackage.take(16)
        var pos = 12
        var patched = 0
        while (pos + 8 <= buf.size) {
            val type = u16(buf, pos)
            val chunkSize = i32(buf, pos + 4)
            if (chunkSize < 8 || pos + chunkSize > buf.size) break
            if (type == RES_TABLE_PACKAGE) {
                val field = pos + 12
                if (field + 32 <= buf.size) {
                    for (i in 0 until 16) {
                        val c = if (i < body.length) body[i].code else 0
                        buf[field + i * 2] = (c and 0xFF).toByte()
                        buf[field + i * 2 + 1] = ((c ushr 8) and 0xFF).toByte()
                    }
                    patched++
                }
                break
            }
            if (type != RES_TABLE_TYPE && type != RES_STRING_POOL_TYPE) break
            pos += chunkSize
        }
        return patched
    }

    private fun isSignatureEntry(name: String): Boolean =
        name.startsWith("META-INF/") &&
            SIGNATURE_SUFFIXES.any { name.uppercase().endsWith(it) }

    private fun utf16(s: String): ByteArray {
        val out = ByteArray(s.length * 2)
        for (i in s.indices) {
            out[i * 2] = (s[i].code and 0xFF).toByte()
            out[i * 2 + 1] = ((s[i].code shr 8) and 0xFF).toByte()
        }
        return out
    }

    private fun countMatches(buf: ByteArray, needle: ByteArray): Int {
        if (needle.isEmpty() || buf.size < needle.size) return 0
        var n = 0
        var i = 0
        while (i <= buf.size - needle.size) {
            if (matches(buf, i, needle)) { n++; i += needle.size } else i++
        }
        return n
    }

    private fun matches(buf: ByteArray, at: Int, needle: ByteArray): Boolean {
        for (j in needle.indices) if (buf[at + j] != needle[j]) return false
        return true
    }

    private fun replaceAll(buf: ByteArray, needle: ByteArray, repl: ByteArray): Int {
        require(needle.size == repl.size) { "Byte-Patch verlangt gleiche Laenge" }
        if (needle.isEmpty() || buf.size < needle.size) return 0
        var n = 0
        var i = 0
        while (i <= buf.size - needle.size) {
            if (matches(buf, i, needle)) {
                System.arraycopy(repl, 0, buf, i, repl.size)
                n++
                i += needle.size
            } else {
                i++
            }
        }
        return n
    }

    private fun patchDex(buf: ByteArray, needle: ByteArray, repl: ByteArray): Int {
        if (countMatches(buf, needle) == 0) return 0
        val wasSorted = dexStringsSorted(buf)
        val copy = buf.copyOf()
        val hits = replaceAll(copy, needle, repl)
        if (hits == 0) return 0
        if (wasSorted && !dexStringsSorted(copy)) return -1
        System.arraycopy(copy, 0, buf, 0, buf.size)
        fixDexHeader(buf)
        return hits
    }

    private fun dexStringsSorted(buf: ByteArray): Boolean = try {
        val count = i32(buf, DEX_STRING_IDS_SIZE)
        val table = i32(buf, DEX_STRING_IDS_OFF)
        if (count <= 0 || table <= 0 || table + count * 4L > buf.size) {
            false
        } else {
            var previous: String? = null
            var sorted = true
            for (k in 0 until count) {
                val at = i32(buf, table + k * 4)
                if (at <= 0 || at >= buf.size) { sorted = false; break }
                val here = readUleb(buf, at)
                val end = indexOfNul(buf, here.next)
                if (end < 0) { sorted = false; break }
                val s = String(buf, here.next, end - here.next, Charsets.UTF_8)
                if (previous != null && s <= previous) { sorted = false; break }
                previous = s
            }
            sorted
        }
    } catch (e: Exception) {
        false
    }

    private fun indexOfNul(buf: ByteArray, from: Int): Int {
        var i = from
        while (i < buf.size) { if (buf[i] == 0.toByte()) return i; i++ }
        return -1
    }

    private data class Uleb(val value: Int, val next: Int)

    private fun readUleb(buf: ByteArray, at: Int): Uleb {
        var result = 0
        var shift = 0
        var i = at
        while (i < buf.size) {
            val b = buf[i].toInt() and 0xFF
            result = result or ((b and 0x7F) shl shift)
            i++
            if (b and 0x80 == 0) break
            shift += 7
            if (shift > 28) break
        }
        return Uleb(result, i)
    }

    private fun u16(buf: ByteArray, at: Int): Int =
        (buf[at].toInt() and 0xFF) or ((buf[at + 1].toInt() and 0xFF) shl 8)

    private fun i32(buf: ByteArray, at: Int): Int =
        (buf[at].toInt() and 0xFF) or
            ((buf[at + 1].toInt() and 0xFF) shl 8) or
            ((buf[at + 2].toInt() and 0xFF) shl 16) or
            ((buf[at + 3].toInt() and 0xFF) shl 24)

    private fun fixDexHeader(buf: ByteArray) {
        val digest = MessageDigest.getInstance("SHA-1")
            .digest(buf.copyOfRange(DEX_BODY_OFF, buf.size))
        System.arraycopy(digest, 0, buf, DEX_SIGNATURE_OFF, 20)
        val adler = Adler32().apply { update(buf, DEX_CHECKSUM_OFF + 4, buf.size - DEX_CHECKSUM_OFF - 4) }
        val sum = adler.value.toInt()
        buf[DEX_CHECKSUM_OFF] = (sum and 0xFF).toByte()
        buf[DEX_CHECKSUM_OFF + 1] = ((sum ushr 8) and 0xFF).toByte()
        buf[DEX_CHECKSUM_OFF + 2] = ((sum ushr 16) and 0xFF).toByte()
        buf[DEX_CHECKSUM_OFF + 3] = ((sum ushr 24) and 0xFF).toByte()
    }

    private fun newSigningKey(): Pair<PrivateKey, X509Certificate> {
        val generator = KeyPairGenerator.getInstance("RSA")
        generator.initialize(2048)
        val pair = generator.generateKeyPair()
        val now = System.currentTimeMillis()
        val subject = X500Name("CN=GlyphOverlay")
        val builder = JcaX509v3CertificateBuilder(
            subject,
            BigInteger.valueOf(now),
            Date(now - 86_400_000L),
            Date(now + 20L * 365 * 86_400_000L),
            subject,
            pair.public as RSAPublicKey
        )
        builder.addExtension(Extension.basicConstraints, true, BasicConstraints(false))
        builder.addExtension(
            Extension.keyUsage, true,
            KeyUsage(KeyUsage.digitalSignature or KeyUsage.nonRepudiation)
        )
        val signer = JcaContentSignerBuilder("SHA256withRSA").build(pair.private)
        val cert = JcaX509CertificateConverter().getCertificate(builder.build(signer))
        return pair.private to cert
    }

    private fun signerCert(ctx: Context): X509Certificate = newSigningKey().second

    private fun sign(ctx: Context, input: File, output: File) {
        val (key, cert) = newSigningKey()
        val signer = ApkSigner.SignerConfig.Builder(
            "glyphoverlay", key, listOf(cert)
        ).build()
        ApkSigner.Builder(listOf(signer)).apply {
            setInputApk(input)
            setOutputApk(output)
            setMinSdkVersion(26)
            setV1SigningEnabled(false)
            setV2SigningEnabled(true)
            setV3SigningEnabled(false)
            setV4SigningEnabled(false)
        }.build().sign()
    }
}
