package com.phoneuse.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalSemanticEmbedderTest {
    @Test
    fun embeddingsAreNormalizedDeterministicAndCosineWithinBounds() {
        val a = LocalSemanticEmbedder.embed("Android project memory")
        val b = LocalSemanticEmbedder.embed("Android project memory")
        assertEquals(1f, LocalSemanticEmbedder.cosine(a, b), 0.0001f)
        assertTrue(LocalSemanticEmbedder.cosine(a, LocalSemanticEmbedder.embed("quantum cooking")) in -1f..1f)
        val norm = kotlin.math.sqrt(a.sumOf { (it * it).toDouble() })
        assertEquals(1.0, norm, 0.0001)
    }

    @Test
    fun semanticScoreRewardsRelatedTextBeyondExactWords() {
        val project = LocalSemanticEmbedder.embed("Kotlin Android project compile errors")
        val query = LocalSemanticEmbedder.embed("Kotlin compile error project")
        val unrelated = LocalSemanticEmbedder.embed("holiday dinner recipe")
        assertTrue(
            "related project memory should score above unrelated text",
            LocalSemanticEmbedder.cosine(query, project) > LocalSemanticEmbedder.cosine(query, unrelated),
        )
    }
}
