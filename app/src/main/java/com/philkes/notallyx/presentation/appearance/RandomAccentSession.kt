package com.philkes.notallyx.presentation.appearance

import kotlin.random.Random

/** Use one palette per process. A new process won't repeat the previous active palette. */
internal class RandomAccentSession(private val random: Random = Random.Default) {
    private var current: Int? = null

    @Synchronized
    fun resolve(size: Int, previous: () -> Int, persist: (Int) -> Unit): Int {
        require(size > 0)
        return current ?: selectRandomAccent(size, previous(), random).also {
            current = it
            persist(it)
        }
    }
}

internal fun selectRandomAccent(size: Int, previous: Int, random: Random): Int {
    if (size <= 1) return 0
    if (previous !in 0 until size) return random.nextInt(size)
    val next = random.nextInt(size - 1)
    return if (next >= previous) next + 1 else next
}
