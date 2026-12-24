package me.paluello.jade.core.covers

import java.io.File
import java.io.IOException

/** The sizes covers are kept in. Screens ask for any width and get the next one up. */
enum class CoverSize(val pixels: Int) {
    /** Lists and grids: kept for the whole library. */
    SMALL(400),
    /** Album page, player and artist photo: kept for downloaded albums and for what has been opened. */
    LARGE(1200);

    companion object {
        fun of(pixels: Int): CoverSize = entries.firstOrNull { it.pixels >= pixels } ?: LARGE
    }
}

/** An image on Jellyfin. The tag changes when the image does; without one, any version will do. */
data class CoverRef(val itemId: String, val tag: String?)

/**
 * Covers kept on the device as plain files, one per image and size.
 *
 * They are found by album, not by web address: Jellyfin's address changes between home, a VPN and Jade-Server's
 * bridge (which gets a new one at every launch), so an ordinary web cache would keep missing.
 */
class CoverStore(private val folder: File) {
    private data class Key(val itemId: String, val size: CoverSize)
    private data class Entry(val tag: String, val bytes: Long)

    private val lock = Any()

    /** What is in [folder], read the first time it is needed. */
    private val entries: MutableMap<Key, Entry> by lazy {
        folder.mkdirs()
        val found = mutableMapOf<Key, Entry>()
        for (file in folder.listFiles() ?: emptyArray()) {
            val parsed = parse(file.name)
            // Left half written when the app was closed.
            if (parsed == null) file.delete() else found[parsed.first] = Entry(parsed.second, file.length())
        }
        found
    }

    /** The image in this size, if it is here and still the current one. */
    fun file(ref: CoverRef, size: CoverSize): File? {
        val key = Key(safe(ref.itemId), size)
        return synchronized(lock) {
            entries[key]?.takeIf { ref.tag == null || it.tag == safe(ref.tag) }?.let { path(key, it) }
        }
    }

    /**
     * The closest thing on the device (another size, or the version before): shown while the right one
     * comes down, and offline.
     */
    fun closestFile(ref: CoverRef, size: CoverSize): File? {
        val id = safe(ref.itemId)
        val tag = ref.tag?.let(::safe)
        return synchronized(lock) {
            val found = CoverSize.entries.mapNotNull { s -> Key(id, s).let { key -> entries[key]?.let { key to it } } }
            val candidates = found.filter { tag == null || it.second.tag == tag }.ifEmpty { found }
            val best = candidates.firstOrNull { it.first.size.pixels >= size.pixels } ?: candidates.lastOrNull()
            best?.let { path(it.first, it.second) }
        }
    }

    /** Written beside and then renamed, so a cover is never there by half. */
    fun save(data: ByteArray, ref: CoverRef, size: CoverSize): File {
        val key = Key(safe(ref.itemId), size)
        val entry = Entry(safe(ref.tag ?: ""), data.size.toLong())
        return synchronized(lock) {
            val old = entries[key]
            val destination = path(key, entry)
            folder.mkdirs()
            val partial = File(folder, destination.name + ".part")
            try {
                partial.writeBytes(data)
                if (!partial.renameTo(destination)) throw IOException("can't save the cover")
            } catch (e: IOException) {
                partial.delete()
                throw e
            }
            // The version before has another name.
            if (old != null && old.tag != entry.tag) path(key, old).delete()
            entries[key] = entry
            destination
        }
    }

    /** Drops the images of what is no longer in the library. */
    fun prune(keeping: List<CoverRef>) {
        val ids = keeping.mapTo(HashSet()) { safe(it.itemId) }
        synchronized(lock) {
            val gone = entries.filterKeys { it.itemId !in ids }
            for ((key, entry) in gone) {
                path(key, entry).delete()
                entries.remove(key)
            }
        }
    }

    fun removeAll() {
        synchronized(lock) {
            for ((key, entry) in entries) path(key, entry).delete()
            entries.clear()
        }
    }

    val bytes: Long get() = synchronized(lock) { entries.values.sumOf { it.bytes } }

    // File names: <item>_<size>_<tag>

    private fun path(key: Key, entry: Entry) = File(folder, "${key.itemId}_${key.size.pixels}_${entry.tag}")

    private fun parse(name: String): Pair<Key, String>? {
        val parts = name.split("_")
        if (parts.size != 3 || parts[0].isEmpty() || parts[2].endsWith(".part")) return null
        val size = CoverSize.entries.firstOrNull { it.pixels.toString() == parts[1] } ?: return null
        return Key(parts[0], size) to parts[2]
    }

    /** Ids and tags are hexadecimal on Jellyfin; anything else is kept out of the file names. */
    private fun safe(text: String) = text.filter { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' }
}
