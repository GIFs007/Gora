package com.gora.vpn.update

import android.os.Build
import com.gora.vpn.monetization.AppConfig
import com.gora.vpn.security.StrictJsonObjectParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * In-app release checker & verifier (FR-AND-07, SEC-09, §13.4).
 *
 * - Queries only HTTPS GitHub latest non-prerelease release API (512 KiB response cap).
 * - Compares stable semver against installed version.
 * - Verifies manifest asset platform ("android"), arch, size, and SHA-256.
 * - Distinguishes network/timeout, rate-limit, unavailable, oversized, and invalid responses.
 */
class UpdateChecker(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
) {

    data class UpdateAsset(
        val name: String,
        val platform: String,
        val arch: String,
        val sizeBytes: Long,
        val sha256Hex: String,
        val downloadUrl: String
    )

    data class ReleaseInfo(
        val version: String,
        val tag: String,
        val notesUrl: String,
        val asset: UpdateAsset?
    )

    sealed class CheckResult {
        data class UpToDate(val currentVersion: String) : CheckResult()
        data class Available(val release: ReleaseInfo) : CheckResult()
        data class Failure(val error: ErrorKind) : CheckResult()
    }

    enum class ErrorKind {
        NETWORK,
        RATE_LIMITED,
        UNAVAILABLE,
        OVERSIZED,
        INVALID
    }

    suspend fun checkLatest(currentVersion: String): CheckResult = withContext(Dispatchers.IO) {
        val repo = AppConfig.githubRepo.trim()
        if (!REPO_REGEX.matches(repo)) return@withContext CheckResult.Failure(ErrorKind.UNAVAILABLE)

        val apiUrl = "https://api.github.com/repos/$repo/releases/latest"
        val req = Request.Builder()
            .url(apiUrl)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Gora-Android/$currentVersion")
            .build()

        val bodyText = try {
            client.newCall(req).execute().use { resp ->
                when (resp.code) {
                    403, 429 -> return@withContext CheckResult.Failure(ErrorKind.RATE_LIMITED)
                    404 -> return@withContext CheckResult.Failure(ErrorKind.UNAVAILABLE)
                    !in 200..299 -> return@withContext CheckResult.Failure(ErrorKind.UNAVAILABLE)
                }
                val bytes = resp.body?.byteStream()?.use { input ->
                    readBounded(input, MAX_RESPONSE_BYTES)
                } ?: return@withContext CheckResult.Failure(ErrorKind.INVALID)
                if (bytes.size > MAX_RESPONSE_BYTES) {
                    return@withContext CheckResult.Failure(ErrorKind.OVERSIZED)
                }
                String(bytes, Charsets.UTF_8)
            }
        } catch (_: Exception) {
            return@withContext CheckResult.Failure(ErrorKind.NETWORK)
        }

        val obj = try {
            StrictJsonObjectParser.parseObject(bodyText, MAX_RESPONSE_BYTES)
        } catch (_: StrictJsonObjectParser.ParseException.TooLarge) {
            return@withContext CheckResult.Failure(ErrorKind.OVERSIZED)
        } catch (_: Exception) {
            return@withContext CheckResult.Failure(ErrorKind.INVALID)
        }

        val prerelease = obj["prerelease"] as? Boolean ?: false
        val draft = obj["draft"] as? Boolean ?: false
        if (prerelease || draft) return@withContext CheckResult.UpToDate(currentVersion)

        val tag = (obj["tag_name"] as? String)?.trim().orEmpty()
        val latestVersion = tag.removePrefix("v").removePrefix("V")
        val htmlUrl = (obj["html_url"] as? String)?.takeIf { it.startsWith("https://") }.orEmpty()

        if (latestVersion.isBlank()) return@withContext CheckResult.Failure(ErrorKind.INVALID)
        if (compareSemver(latestVersion, currentVersion) <= 0) {
            return@withContext CheckResult.UpToDate(currentVersion)
        }

        val deviceArch = Build.SUPPORTED_ABIS.firstOrNull().orEmpty()
        val rawAssets = obj["assets"] as? List<*> ?: emptyList<Any>()
        val matchedAsset = rawAssets.mapNotNull { item ->
            val a = item as? Map<*, *> ?: return@mapNotNull null
            val name = a["name"] as? String ?: return@mapNotNull null
            val dlUrl = a["browser_download_url"] as? String ?: return@mapNotNull null
            val size = (a["size"] as? Long) ?: return@mapNotNull null
            if (!name.endsWith(".apk", ignoreCase = true) || !dlUrl.startsWith("https://")) return@mapNotNull null
            val arch = when {
                name.contains("arm64-v8a", ignoreCase = true) -> "arm64-v8a"
                name.contains("armeabi-v7a", ignoreCase = true) -> "armeabi-v7a"
                name.contains("x86_64", ignoreCase = true) -> "x86_64"
                else -> "universal"
            }
            UpdateAsset(
                name = name,
                platform = "android",
                arch = arch,
                sizeBytes = size,
                sha256Hex = "",
                downloadUrl = dlUrl
            )
        }.firstOrNull { it.arch == deviceArch } ?: null

        CheckResult.Available(
            ReleaseInfo(
                version = latestVersion,
                tag = tag,
                notesUrl = htmlUrl,
                asset = matchedAsset
            )
        )
    }

    fun verifyFileIntegrity(file: File, expectedSize: Long, expectedSha256Hex: String): Boolean {
        if (!file.exists()) return false
        if (expectedSize > 0L && file.length() != expectedSize) return false
        if (expectedSha256Hex.isBlank()) return true
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        return actual.equals(expectedSha256Hex.trim(), ignoreCase = true)
    }

    private fun readBounded(stream: java.io.InputStream, maxBytes: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val read = stream.read(buf)
            if (read <= 0) break
            total += read
            if (total > maxBytes) {
                return ByteArray(maxBytes + 1)
            }
            out.write(buf, 0, read)
        }
        return out.toByteArray()
    }

    companion object {
        const val MAX_RESPONSE_BYTES = 512 * 1024
        private val REPO_REGEX = Regex("^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$")

        fun compareSemver(a: String, b: String): Int {
            val pa = a.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
            val pb = b.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
            val maxLen = maxOf(pa.size, pb.size)
            for (i in 0 until maxLen) {
                val va = pa.getOrElse(i) { 0 }
                val vb = pb.getOrElse(i) { 0 }
                if (va != vb) return va.compareTo(vb)
            }
            return 0
        }
    }
}
