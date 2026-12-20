package com.example.smartkeyboard.dictionary

import org.junit.Assert.assertEquals
import org.junit.Test

class BigramChainPolicyTest {
    @Test
    fun chainsMultipleCommittedWordsSequentially() {
        assertEquals(
            listOf("مرحبا" to "بك", "بك" to "في", "في" to "بغداد"),
            BigramChainPolicy.chain("مرحبا", listOf("بك", "في", "بغداد"))
        )
    }

    @Test
    fun handlesMissingPreviousAndSingleWord() {
        assertEquals(
            listOf("سلام" to "عليكم"),
            BigramChainPolicy.chain(null, listOf("سلام", "عليكم"))
        )
        assertEquals(emptyList<Pair<String, String>>(), BigramChainPolicy.chain(null, listOf("وحيدة")))
        assertEquals(
            listOf("اول" to "ثاني"),
            BigramChainPolicy.chain("اول", listOf("ثاني"))
        )
        assertEquals(emptyList<Pair<String, String>>(), BigramChainPolicy.chain("اول", emptyList()))
    }
}
