package me.paluello.jade.core.logic

/** The songs the player goes through and which one is playing. Pure value logic, so it is testable. */
data class PlayQueue<E>(val items: List<E> = emptyList(), val index: Int = 0) {
    init {
        require(items.isEmpty() || index in items.indices) { "index out of range" }
    }

    val current: E? get() = items.getOrNull(index)
    val hasNext: Boolean get() = index + 1 < items.size
    /** Songs after the current one. */
    val upcoming: List<E> get() = if (items.isEmpty()) emptyList() else items.subList(index + 1, items.size)

    fun select(newIndex: Int): PlayQueue<E> = if (newIndex in items.indices) copy(index = newIndex) else this

    /** "Riproduci dopo": right after the current song. */
    fun insertNext(new: List<E>): PlayQueue<E> {
        if (items.isEmpty()) return PlayQueue(new, 0)
        return copy(items = items.subList(0, index + 1) + new + items.subList(index + 1, items.size))
    }

    /** "Aggiungi in coda": at the end. */
    fun append(new: List<E>): PlayQueue<E> = if (items.isEmpty()) PlayQueue(new, 0) else copy(items = items + new)

    /** Removes a song other than the one playing. */
    fun remove(position: Int): PlayQueue<E> {
        if (position !in items.indices || position == index) return this
        val list = items.toMutableList().apply { removeAt(position) }
        return PlayQueue(list, if (position < index) index - 1 else index)
    }

    /** Moves one upcoming song. [from] and [to] count from the first upcoming song. */
    fun moveUpcoming(from: Int, to: Int): PlayQueue<E> {
        val tail = upcoming.toMutableList()
        if (from !in tail.indices) return this
        val song = tail.removeAt(from)
        tail.add(to.coerceIn(0, tail.size), song)
        return copy(items = items.subList(0, index + 1) + tail)
    }

    /** Replaces the songs after the current one (shuffle, smart shuffle). */
    fun replaceUpcoming(new: List<E>): PlayQueue<E> {
        if (items.isEmpty()) return PlayQueue(new, 0)
        return copy(items = items.subList(0, index + 1) + new)
    }

    companion object {
        fun <E> of(items: List<E>, index: Int): PlayQueue<E> =
            PlayQueue(items, if (items.isEmpty()) 0 else index.coerceIn(0, items.size - 1))
    }
}

/** The pure parts of shuffle and smart shuffle. */
object SmartShuffle {
    /** Puts one suggestion after every [every] songs. Suggestions left over go at the end, so the music goes on. */
    fun <E> interleave(songs: List<E>, suggestions: List<E>, every: Int): List<E> {
        val step = maxOf(every, 1)
        val result = mutableListOf<E>()
        val pending = ArrayDeque(suggestions)
        songs.forEachIndexed { offset, song ->
            result += song
            if ((offset + 1) % step == 0 && pending.isNotEmpty()) result += pending.removeFirst()
        }
        result += pending
        return result
    }

    /**
     * Shuffle off: the songs still to play go back in their [original] order. Songs added while
     * shuffled (not in [original]) stay after them, in the order they have now.
     */
    fun <E, K> restoreOrder(upcoming: List<E>, original: List<E>, id: (E) -> K): List<E> {
        val available = mutableMapOf<K, Int>()
        for (song in upcoming) available[id(song)] = (available[id(song)] ?: 0) + 1
        val taken = mutableMapOf<K, Int>()
        val result = mutableListOf<E>()
        for (song in original) {
            val key = id(song)
            val left = available[key] ?: 0
            if (left > 0) {
                available[key] = left - 1
                taken[key] = (taken[key] ?: 0) + 1
                result += song
            }
        }
        val seen = mutableMapOf<K, Int>()
        for (song in upcoming) {
            val key = id(song)
            seen[key] = (seen[key] ?: 0) + 1
            if (seen[key]!! > (taken[key] ?: 0)) result += song
        }
        return result
    }
}
