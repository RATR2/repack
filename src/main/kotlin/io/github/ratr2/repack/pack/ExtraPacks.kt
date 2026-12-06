package io.github.ratr2.repack.pack

import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Packs of other plugins that Repack hosts and sends together with its own, because those plugins (BetterModel, for one) build a pack but do not send it.
 * They are zip files inside the plugins folder: the ones the config lists, and BetterModel's own when it is installed. Each keeps its own id, so a client holds it
 * next to Repack's pack, and is read again when the file changes.
 */
class ExtraPacks(
    private val plugins: File,
    private val listed: () -> List<String>,
    private val betterModel: () -> Boolean,
    private val warn: (String) -> Unit = {},
) {

    class Pack(val name: String, val id: UUID, val file: File, val sha1: String, private val bytes: ByteArray) {
        fun read(): ByteArray = bytes

        /** Its files and the characters of its fonts, read once. */
        val contents: PackContents by lazy { PackContents.scan(bytes) }
    }

    private val cache = ConcurrentHashMap<String, Pack>()
    private val warned = ConcurrentHashMap.newKeySet<String>()

    /** The packs that exist now. A file that changed since the last call is read again. */
    fun all(): List<Pack> {
        val paths = ArrayList<String>(listed().map { it.trim() }.filter { it.isNotEmpty() })
        if (betterModel() && BETTERMODEL !in paths) paths += BETTERMODEL
        val found = ArrayList<Pack>()
        for (path in paths.distinct()) load(path)?.let(found::add)
        cache.keys.retainAll(found.map { it.name }.toSet())
        return found
    }

    /** The bytes of the extra pack served as `<sha1>.zip`, or null when it is not one. */
    fun bytes(file: String): ByteArray? {
        val sha1 = file.removeSuffix(".zip")
        return all().firstOrNull { it.sha1 == sha1 }?.read()
    }

    private fun load(path: String): Pack? {
        val file = File(plugins, path)
        if (!path.endsWith(".zip", ignoreCase = true) || !inside(file)) {
            problem(path, "$path: an extra pack is a .zip file inside the plugins folder.")
            return null
        }
        if (!file.isFile) {
            // BetterModel writes its pack when it starts; a missing one is not worth a warning for the automatic entry.
            if (path != BETTERMODEL) problem(path, "$path: there is no such file in the plugins folder.")
            return null
        }
        val known = cache[path]
        if (known != null && known.file.length() == file.length() && known.file.lastModified() == lastSeen[path]) return known
        val bytes = try {
            file.readBytes()
        } catch (e: java.io.IOException) {
            problem(path, "$path: could not be read (${e.message}).")
            return null
        }
        lastSeen[path] = file.lastModified()
        val pack = Pack(path, UUID.nameUUIDFromBytes("repack-extra:$path".toByteArray()), file, sha1(bytes), bytes)
        cache[path] = pack
        return pack
    }

    private val lastSeen = ConcurrentHashMap<String, Long>()

    private fun inside(file: File): Boolean = runCatching { file.canonicalFile.toPath().startsWith(plugins.canonicalFile.toPath()) }.getOrDefault(false)

    private fun problem(key: String, text: String) {
        if (warned.add(key)) warn(text)
    }

    companion object {
        const val BETTERMODEL = "BetterModel/build.zip"

        fun sha1(bytes: ByteArray): String = MessageDigest.getInstance("SHA-1").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
