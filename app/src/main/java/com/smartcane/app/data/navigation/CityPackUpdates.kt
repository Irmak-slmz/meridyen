package com.smartcane.app.data.navigation

import android.content.Context
import com.akillibaston.data.nav.CityPackManager
import com.akillibaston.domain.nav.CityPackManifest
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.InputStream
import java.net.URL
import javax.inject.Inject
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

class CityPackUpdates @Inject constructor(@ApplicationContext context: Context) {
    private val temp = context.cacheDir
    private val preferences = context.getSharedPreferences("navigation-pack-source", Context.MODE_PRIVATE)

    fun source(): String = preferences.getString("manifest", "").orEmpty()

    fun setSource(value: String) {
        if (value.isNotBlank()) https(value)
        preferences.edit().putString("manifest", value.trim()).apply()
    }

    suspend fun download(
        url: String,
        current: CityPackManifest,
        install: suspend (File, String, String, Int) -> CityPackManifest,
    ): CityPackManifest? = withContext(Dispatchers.IO) {
        val manifest = JSONObject(request(https(url)) { stream ->
            val bytes = ByteArray(65537)
            var size = 0
            while (size < bytes.size) {
                val count = stream.read(bytes, size, bytes.size - size)
                if (count < 0) break
                size += count
            }
            require(size <= 65536)
            bytes.decodeToString(0, size)
        })
        val city = manifest.getString("city_id")
        val id = manifest.getString("pack_id")
        val version = manifest.getInt("pack_version")
        require(city == current.cityId)
        if (version <= current.packVersion) return@withContext null
        val expected = manifest.getString("sha256")
        require(expected.matches(Regex("[0-9a-fA-F]{64}")))
        val file = File.createTempFile("offline-city-", ".zip", temp)
        try {
            request(https(manifest.getString("zip_url"))) { input ->
                file.outputStream().buffered().use { output ->
                    val buffer = ByteArray(65536)
                    var size = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        size += count
                        require(size <= 64L * 1024 * 1024) { "İndirilen paket çok büyük." }
                        output.write(buffer, 0, count)
                    }
                }
            }
            require(CityPackManager.sha256Hex(file).equals(expected, ignoreCase = true))
            install(file, city, id, version)
        } finally {
            file.delete()
        }
    }

    private fun https(value: String): URL = URL(value.trim()).also {
        require(it.protocol == "https" && it.host.isNotBlank() && it.userInfo == null && it.ref == null) {
            "HTTPS manifest adresi gerekli."
        }
    }

    private fun <T> request(url: URL, read: (InputStream) -> T): T {
        val connection = url.openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            require(connection.responseCode == 200) { "Paket sunucusu yanıt vermedi." }
            return connection.inputStream.buffered().use(read)
        } finally {
            connection.disconnect()
        }
    }
}
