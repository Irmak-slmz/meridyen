package com.akillibaston.data.nav

import com.akillibaston.domain.nav.CityPackManifest
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import org.json.JSONObject

class CityPackManager(private val packsRootDir: File) {

    @Synchronized
    fun installFromZip(
        zipStream: InputStream,
        packFolderName: String? = null,
        validate: (File, CityPackManifest) -> Unit = { _, _ -> },
    ): Result<CityPackManifest> = runCatching {
        check(packsRootDir.isDirectory || packsRootDir.mkdirs())
        val staging = Files.createTempDirectory(packsRootDir.toPath(), ".incoming-").toFile()
        try {
            extract(zipStream, staging)
            val manifest = verifyInstalledPack(staging).getOrThrow()
            validate(staging, manifest)
            val target = child(packsRootDir, packFolderName ?: manifest.packId)
            if (target.exists()) {
                val existing = verifyInstalledPack(target).getOrThrow()
                require(existing == manifest) { "Bu paket kimliği başka bir içeriğe ait." }
                validate(target, existing)
            } else {
                Files.move(staging.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            }
            manifest
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun extract(input: InputStream, root: File) {
        val entries = mutableSetOf<String>()
        val buffer = ByteArray(65536)
        var total = 0L
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name.removeSuffix("/")
                require(entries.add(name) && entries.size <= 2048) { "Geçersiz ZIP dosya listesi." }
                val file = child(root, name)
                if (entry.isDirectory) {
                    file.mkdirs()
                } else {
                    file.parentFile?.mkdirs()
                    file.outputStream().use { output ->
                        while (true) {
                            val count = zip.read(buffer)
                            if (count < 0) break
                            total += count
                            require(total <= MAX_UNPACKED_BYTES) { "Şehir paketi çok büyük." }
                            output.write(buffer, 0, count)
                        }
                    }
                }
                zip.closeEntry()
            }
        }
    }

    fun verifyInstalledPack(packDir: File): Result<CityPackManifest> = runCatching {
        val file = child(packDir, "manifest.json")
        require(file.isFile && file.length() in 1L..1_048_576L) { "Manifest bulunamadı veya geçersiz." }
        val json = JSONObject(file.readText())
        require(json.getInt("schema_version") == 1) { "Paket şeması desteklenmiyor." }
        val packId = json.getString("pack_id")
        val version = json.getInt("pack_version")
        require(packId.matches(Regex("[a-zA-Z0-9_-]{1,100}")) && version > 0) { "Paket kimliği geçersiz." }
        val hashes = json.getJSONObject("sha256")
        val checksums = hashes.keys().asSequence().associateWith { hashes.getString(it) }
        require(checksums.keys.containsAll(listOf("graph.bin", "places.sqlite"))) { "Paketin temel dosyaları eksik." }
        val actualFiles = packDir.walkTopDown().filter { it.isFile }.map { it.relativeTo(packDir).invariantSeparatorsPath }.toSet()
        require(actualFiles == checksums.keys + "manifest.json") { "Manifest ve paket içeriği eşleşmiyor." }
        for ((path, expected) in checksums) {
            require(expected.matches(Regex("[0-9a-fA-F]{64}")) && sha256Hex(child(packDir, path)).equals(expected, true)) {
                "Dosya sağlaması eşleşmedi: $path"
            }
        }
        val attr = json.getJSONObject("attributions")
        CityPackManifest(
            packId, version, json.getString("city_id"), json.getString("city_name"),
            json.optString("osm_data_timestamp"), attr.getString("map_data"),
            attr.optString("encyclopedia"), checksums,
        )
    }

    private fun child(root: File, relative: String): File {
        require(relative.split('/').all { it.isNotEmpty() && it != "." && it != ".." } &&
            '\\' !in relative && ':' !in relative) { "Geçersiz paket yolu." }
        return File(root, relative).also {
            require(it.canonicalPath.startsWith(root.canonicalPath + File.separator)) { "Paket dizini dışına çıkılamaz." }
        }
    }

    companion object {
        private const val MAX_UNPACKED_BYTES = 96L * 1024 * 1024

        fun sha256Hex(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(65536)
            file.inputStream().use { input ->
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
