package com.phoneuse.memory

import kotlin.math.sqrt

/**
 * Lightweight offline semantic retrieval primitives.
 *
 * This is intentionally not a transformer model: it creates deterministic hashing vectors from
 * character n-grams and token features, then compares them by cosine similarity. It provides a
 * practical offline embedding-like signal on-device without native ML dependencies, but it cannot
 * replace neural embeddings for deep paraphrase semantics.
 */
object LocalSemanticEmbedder {
    const val DIMENSIONS = 256

    fun embed(text: String): FloatArray {
        val vector = FloatArray(DIMENSIONS)
        val normalized = text.lowercase()
        val tokens = normalized.split(Regex("[^\\p{L}\\p{N}_]+")).filter { it.length >= 2 }
        for ((index, token) in tokens.withIndex()) {
            add(vector, stableHash("tok:$token"), 1f)
            if (index > 0) add(vector, stableHash("bigram:${tokens[index - 1]} $token"), 0.65f)
            val compact = token.filter { it.isLetterOrDigit() }
            if (compact.length >= 4) {
                for (i in 0..compact.length - 3) {
                    add(vector, stableHash("tri:${compact.substring(i, i + 3)}"), 0.22f)
                }
            }
        }
        return normalize(vector)
    }

    fun cosine(left: FloatArray, right: FloatArray): Float {
        require(left.size == right.size) { "embedding dimensions differ" }
        var sum = 0f
        for (i in left.indices) sum += left[i] * right[i]
        return sum.coerceIn(-1f, 1f)
    }

    private fun add(vector: FloatArray, hash: Int, weight: Float) {
        val index = (hash and Int.MAX_VALUE) % vector.size
        val sign = if (hash and 1 == 0) 1f else -1f
        vector[index] += sign * weight
    }

    private fun normalize(vector: FloatArray): FloatArray {
        var sum = 0f
        for (v in vector) sum += v * v
        val norm = sqrt(sum)
        if (norm > 0f) for (i in vector.indices) vector[i] /= norm
        return vector
    }

    /** Stable FNV-1a hash; unlike String.hashCode this is stable across Android/JVM implementations. */
    private fun stableHash(value: String): Int {
        var hash = 0x811c9dc5.toInt()
        for (ch in value) {
            hash = hash xor ch.code
            hash *= 0x01000193
        }
        return hash
    }
}
