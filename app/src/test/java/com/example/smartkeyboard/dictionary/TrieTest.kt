package com.example.smartkeyboard.dictionary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** اختبارات وحدة لـ Trie — توصية الوثيقة §9 */
class TrieTest {

    @Test
    fun `suggests words by prefix sorted by count`() {
        val trie = Trie()
        trie.insert("سلام", 5)
        trie.insert("سلامة", 3)
        trie.insert("سلك", 10)

        val result = trie.suggest("سلا", 5)
        assertTrue(result.contains("سلام"))
        assertTrue(result.contains("سلامة"))
        assertEquals(listOf("سلام", "سلامة"), result) // 5 > 3
    }

    @Test
    fun `returns empty for unknown prefix`() {
        val trie = Trie()
        trie.insert("كتاب", 1)
        assertEquals(emptyList<String>(), trie.suggest("xyz", 5))
    }

    @Test
    fun `respects limit`() {
        val trie = Trie()
        for (i in 0 until 20) trie.insert("كلمة$i", i + 1)
        assertEquals(3, trie.suggest("كلمة", 3).size)
    }

    @Test
    fun `exact word counts as match`() {
        val trie = Trie()
        trie.insert("بيت", 1)
        trie.insert("بيتون", 2)
        val result = trie.suggest("بيت", 10)
        assertEquals(listOf("بيتون", "بيت"), result)
    }

    @Test
    fun `clear empties the trie`() {
        val trie = Trie()
        trie.insert("أي", 1)
        assertEquals(1, trie.size())
        trie.clear()
        assertEquals(0, trie.size())
        assertEquals(emptyList<String>(), trie.suggest("أي", 5))
    }

    @Test
    fun `empty prefix returns empty`() {
        val trie = Trie()
        trie.insert("نور", 1)
        assertEquals(emptyList<String>(), trie.suggest("", 5))
    }

    @Test
    fun `tie breaking prefers lexicographically smaller words`() {
        val trie = Trie()
        trie.insert("abc", 5)
        trie.insert("aaa", 5)
        trie.insert("aab", 5)
        trie.insert("abd", 5)
        assertEquals(listOf("aaa", "aab"), trie.suggest("a", 2))
    }

    @Test
    fun `branch and bound matches naive top-k across fifty thousand words`() {
        val trie = Trie()
        val entries = ArrayList<Pair<String, Int>>(50_000)
        val prefixes = listOf("a", "b", "c", "م", "س")
        for (i in 0 until 50_000) {
            val word = "${prefixes[i % prefixes.size]}w$i"
            val count = (i * 37) % 1000 + 1
            entries.add(word to count)
            trie.insert(word, count)
        }
        val expected = entries
            .filter { it.first.startsWith("م") }
            .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first })
            .take(8)
            .map { it.first }
        assertEquals(expected, trie.suggest("م", 8))
    }
}
