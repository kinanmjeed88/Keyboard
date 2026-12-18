package com.example.smartkeyboard

import android.content.Context
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.smartkeyboard.dictionary.BigramEntity
import com.example.smartkeyboard.dictionary.DictionaryFileException
import com.example.smartkeyboard.dictionary.DictionaryFileImporter
import com.example.smartkeyboard.dictionary.DictionaryWord
import com.example.smartkeyboard.dictionary.DictionaryDatabase
import com.example.smartkeyboard.dictionary.LocalPredictor
import com.example.smartkeyboard.dictionary.ParsedDictionary
import com.example.smartkeyboard.dictionary.WordEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DictionaryImportInstrumentedTest {
    private lateinit var context: Context
    private lateinit var database: DictionaryDatabase
    private lateinit var importer: DictionaryFileImporter
    private lateinit var previousWords: List<WordEntity>
    private lateinit var previousBigrams: List<BigramEntity>

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = DictionaryDatabase.get(context)
        importer = DictionaryFileImporter(context)
        runBlocking {
            previousWords = database.wordDao().snapshot(1_000_000)
            previousBigrams = database.bigramDao().snapshot(1_000_000)
            database.openHelper.writableDatabase.execSQL("DROP TRIGGER IF EXISTS fail_dictionary_import")
            database.withTransaction {
                database.bigramDao().clear()
                database.wordDao().clear()
            }
        }
    }

    @After
    fun tearDown() {
        runBlocking {
            database.openHelper.writableDatabase.execSQL("DROP TRIGGER IF EXISTS fail_dictionary_import")
            database.withTransaction {
                database.bigramDao().clear()
                database.wordDao().clear()
                if (previousWords.isNotEmpty()) database.wordDao().insertAll(previousWords)
                if (previousBigrams.isNotEmpty()) database.bigramDao().insertAll(previousBigrams)
            }
        }
    }

    @Test
    fun mergePreservesFrequencyAndImportedWordsReachPredictor() = runBlocking {
        database.wordDao().insert(WordEntity("hello", count = 7, lastUsed = 1L, displayWord = "Old"))

        val result = importer.importParsed(ParsedDictionary(
            words = listOf(DictionaryWord("hello", "Hello"), DictionaryWord("عالم", "عالم")),
            duplicateLines = 2
        ))

        assertEquals(1, result.added)
        assertEquals(1, result.existing)
        assertEquals(2, result.duplicateLines)
        assertEquals(7, database.wordDao().find("hello")?.count)
        assertEquals("Hello", database.wordDao().find("hello")?.displayWord)

        val predictor = LocalPredictor(context)
        predictor.reload()
        assertTrue(predictor.suggestForPrefix("he", 8).contains("Hello"))
        assertTrue(predictor.suggestForPrefix("عا", 8).contains("عالم"))
    }

    @Test
    fun writeFailureRollsBackEveryWordAndDisplayChange() = runBlocking {
        database.wordDao().insert(WordEntity("keep", count = 4, lastUsed = 1L, displayWord = "Keep"))
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_dictionary_import BEFORE INSERT ON words " +
                "WHEN NEW.word = 'explode' BEGIN " +
                "SELECT RAISE(ABORT, 'forced dictionary import failure'); END"
        )

        val error = expectFailure {
            importer.importParsed(ParsedDictionary(
                words = listOf(
                    DictionaryWord("keep", "Changed"),
                    DictionaryWord("valid", "Valid"),
                    DictionaryWord("explode", "Explode")
                ),
                duplicateLines = 0
            ))
        }

        assertEquals(DictionaryFileException.Reason.IMPORT_FAILED, error.reason)
        assertEquals("Keep", database.wordDao().find("keep")?.displayWord)
        assertEquals(4, database.wordDao().find("keep")?.count)
        assertNull(database.wordDao().find("valid"))
        assertNull(database.wordDao().find("explode"))
    }

    private suspend fun expectFailure(operation: suspend () -> Unit): DictionaryFileException {
        try {
            operation()
        } catch (error: DictionaryFileException) {
            return error
        }
        throw AssertionError("Expected DictionaryFileException")
    }
}
