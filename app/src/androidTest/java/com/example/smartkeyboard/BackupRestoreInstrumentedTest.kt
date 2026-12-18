package com.example.smartkeyboard

import android.content.Context
import android.content.res.Configuration
import android.net.Uri
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.smartkeyboard.backup.BackupException
import com.example.smartkeyboard.backup.BackupPayload
import com.example.smartkeyboard.backup.BackupPolicy
import com.example.smartkeyboard.backup.BackupRepository
import com.example.smartkeyboard.backup.BigramBackup
import com.example.smartkeyboard.backup.ClipboardBackup
import com.example.smartkeyboard.backup.ClipboardEntryBackup
import com.example.smartkeyboard.backup.DictionaryBackup
import com.example.smartkeyboard.backup.SettingsBackup
import com.example.smartkeyboard.backup.WordBackup
import com.example.smartkeyboard.data.AppSettings
import com.example.smartkeyboard.data.AppSettingsSnapshot
import com.example.smartkeyboard.data.SecurePrefs
import com.example.smartkeyboard.dictionary.BigramEntity
import com.example.smartkeyboard.dictionary.DictionaryDatabase
import com.example.smartkeyboard.dictionary.WordEntity
import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackupRestoreInstrumentedTest {
    private lateinit var context: Context
    private lateinit var database: DictionaryDatabase
    private lateinit var secure: SecurePrefs
    private lateinit var settings: AppSettings
    private lateinit var repository: BackupRepository
    private lateinit var previousWords: List<WordEntity>
    private lateinit var previousBigrams: List<BigramEntity>
    private lateinit var previousSettings: AppSettingsSnapshot
    private lateinit var previousSecure: SecureSnapshot

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = DictionaryDatabase.get(context)
        secure = SecurePrefs(context)
        settings = AppSettings(context)
        repository = BackupRepository(context)
        previousSettings = settings.snapshot()
        previousSecure = secure.snapshotForTest()
        runBlocking {
            previousWords = database.wordDao().snapshot(1_000_000)
            previousBigrams = database.bigramDao().snapshot(1_000_000)
            database.openHelper.writableDatabase.execSQL("DROP TRIGGER IF EXISTS fail_word_restore")
            database.withTransaction {
                database.bigramDao().clear()
                database.wordDao().clear()
            }
        }
    }

    @After
    fun tearDown() {
        runBlocking {
            database.openHelper.writableDatabase.execSQL("DROP TRIGGER IF EXISTS fail_word_restore")
            database.withTransaction {
                database.bigramDao().clear()
                database.wordDao().clear()
                if (previousWords.isNotEmpty()) database.wordDao().insertAll(previousWords)
                if (previousBigrams.isNotEmpty()) database.bigramDao().insertAll(previousBigrams)
            }
            assertTrue(secure.writeClipData(previousSecure.clipData))
        }
        settings.restore(previousSettings)
        secure.historyEnabled = previousSecure.historyEnabled
        secure.saveConnection(previousSecure.apiKey, previousSecure.baseUrl, previousSecure.modelName)
        secure.setKeyboardHeightDp(Configuration.ORIENTATION_PORTRAIT, previousSecure.portraitHeight)
        secure.setKeyboardHeightDp(Configuration.ORIENTATION_LANDSCAPE, previousSecure.landscapeHeight)
    }

    @Test
    fun exportIsReadablePlainJsonAndReadBackRequiresNoPassword() = runBlocking {
        database.wordDao().insert(WordEntity("مدرسه", 2, 10L, "مدرسة"))
        secure.saveConnection("device-secret", "https://example.com/v1", "model")
        assertTrue(secure.writeClipData(clipJson("نص عربي")))
        val file = File(context.cacheDir, "plain-backup-test.json")
        val uri = Uri.fromFile(file)
        try {
            repository.export(uri)

            val json = file.readText(Charsets.UTF_8)
            assertTrue(json.startsWith("{"))
            assertTrue(json.contains("مدرسة"))
            assertTrue(json.contains("نص عربي"))
            assertFalse(json.contains("password"))
            assertFalse(json.contains("encrypted"))
            assertFalse(json.contains("apiKey"))
            assertFalse(json.contains("device-secret"))

            val restored = repository.read(uri)
            assertEquals(BackupPolicy.FORMAT_VERSION, restored.formatVersion)
            assertEquals("مدرسة", restored.dictionary.words.single().displayWord)
            assertEquals("نص عربي", restored.clipboard.entries.single().text)
        } finally {
            file.delete()
        }
    }

    @Test
    fun verifiedRestorePreservesAllFieldsAndRefreshesPersistentState() = runBlocking {
        secure.saveConnection("device-secret", "https://old.example.com/v1", "old-model")
        assertTrue(secure.writeClipData("[]"))
        val payload = samplePayload()

        repository.restore(payload)

        val words = database.wordDao().snapshot(20).map {
            WordBackup(it.word, it.displayWord, it.count, it.lastUsed)
        }
        val bigrams = database.bigramDao().snapshot(20).map {
            BigramBackup(it.id, it.prev, it.next, it.count)
        }
        assertEquals(payload.dictionary.words.sortedBy { it.word }, words)
        assertEquals(payload.dictionary.bigrams.sortedBy { it.id }, bigrams)
        assertEquals(payload.settings.themeMode, settings.themeMode)
        assertEquals(payload.settings.haptics, settings.haptics)
        assertEquals(payload.settings.baseUrl, secure.baseUrl)
        assertEquals(payload.settings.modelName, secure.modelName)
        assertEquals(payload.settings.heightPortraitDp,
            secure.getKeyboardHeightDp(Configuration.ORIENTATION_PORTRAIT))
        assertEquals("", secure.apiKey) // changed server must not inherit the old credential
        val clips = JSONArray(secure.clipData)
        assertEquals(payload.clipboard.entries.size, clips.length())
        assertEquals(payload.clipboard.entries[0].text, clips.getJSONObject(0).getString("text"))
        assertEquals(payload.clipboard.entries[0].pinned, clips.getJSONObject(0).getBoolean("pinned"))
    }

    @Test
    fun sameServerRestoreDoesNotDiscardExistingCredential() = runBlocking {
        val payload = samplePayload()
        secure.saveConnection("device-secret", payload.settings.baseUrl, "old-model")
        repository.restore(payload)
        assertEquals("device-secret", secure.apiKey)
    }

    @Test
    fun invalidPayloadIsRejectedBeforeAnyWrite() = runBlocking {
        database.wordDao().insert(WordEntity("existing", 2, 10L, "Existing"))
        settings.themeMode = "light"
        assertTrue(secure.writeClipData(clipJson("keep")))
        val beforeClips = secure.clipData
        val invalid = samplePayload().copy(
            settings = samplePayload().settings.copy(heightPortraitDp = 999)
        )

        expectFailure { repository.restore(invalid) }

        assertEquals("existing", database.wordDao().find("existing")?.word)
        assertEquals("light", settings.themeMode)
        assertEquals(beforeClips, secure.clipData)
    }

    @Test
    fun databaseFailureRollsBackRoomAndLeavesPreferencesUntouched() = runBlocking {
        database.wordDao().insert(WordEntity("existing", 2, 10L, "Existing"))
        settings.themeMode = "light"
        secure.saveConnection("keep-secret", "https://keep.example.com/v1", "keep-model")
        assertTrue(secure.writeClipData(clipJson("keep")))
        val beforeClips = secure.clipData
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_word_restore BEFORE INSERT ON words " +
                "WHEN NEW.word = 'explode' BEGIN " +
                "SELECT RAISE(ABORT, 'forced restore failure'); END"
        )
        val payload = samplePayload().copy(
            dictionary = DictionaryBackup(
                words = listOf(WordBackup("explode", "explode", 1, 1L)),
                bigrams = emptyList()
            )
        )

        val error = expectFailure { repository.restore(payload) }

        assertEquals(BackupException.Reason.RESTORE_VERIFICATION_FAILED, error.reason)
        assertEquals("Existing", database.wordDao().find("existing")?.displayWord)
        assertNull(database.wordDao().find("explode"))
        assertEquals("light", settings.themeMode)
        assertEquals("keep-secret", secure.apiKey)
        assertEquals(beforeClips, secure.clipData)
    }

    private suspend fun expectFailure(operation: suspend () -> Unit): BackupException {
        try {
            operation()
        } catch (error: BackupException) {
            return error
        }
        throw AssertionError("Expected BackupException")
    }

    private fun samplePayload() = BackupPayload(
        formatVersion = BackupPolicy.FORMAT_VERSION,
        appVersion = "instrumented-test",
        createdAtEpochMillis = 1_700_000_000_000L,
        dictionary = DictionaryBackup(
            words = listOf(
                WordBackup("hello", "Hello", 4, 123L),
                WordBackup("world", "World", 2, 124L)
            ),
            bigrams = listOf(BigramBackup(9, "hello", "world", 3))
        ),
        clipboard = ClipboardBackup(
            listOf(
                ClipboardEntryBackup("first\nsecond", pinned = true),
                ClipboardEntryBackup("نص عربي", pinned = false)
            )
        ),
        settings = SettingsBackup(
            themeMode = "dark",
            haptics = false,
            showNumberRow = false,
            arabicNumerals = false,
            learningEnabled = false,
            suggestionsEnabled = true,
            aiToolsEnabled = false,
            clipboardQuickActionEnabled = false,
            autoProofreadEnabled = false,
            clipboardHistoryEnabled = true,
            heightPortraitDp = 300,
            heightLandscapeDp = 220,
            baseUrl = "https://new.example.com/v1",
            modelName = "new-model"
        )
    )

    private fun clipJson(text: String) = JSONArray()
        .put(JSONObject().put("text", text).put("pinned", false))
        .toString()

    private fun SecurePrefs.snapshotForTest() = SecureSnapshot(
        historyEnabled = historyEnabled,
        clipData = clipData,
        apiKey = apiKey,
        baseUrl = baseUrl,
        modelName = modelName,
        portraitHeight = getKeyboardHeightDp(Configuration.ORIENTATION_PORTRAIT),
        landscapeHeight = getKeyboardHeightDp(Configuration.ORIENTATION_LANDSCAPE)
    )

    private data class SecureSnapshot(
        val historyEnabled: Boolean,
        val clipData: String,
        val apiKey: String,
        val baseUrl: String,
        val modelName: String,
        val portraitHeight: Int,
        val landscapeHeight: Int
    )
}
