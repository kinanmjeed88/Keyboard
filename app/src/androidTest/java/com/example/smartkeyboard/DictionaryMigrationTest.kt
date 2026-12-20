package com.example.smartkeyboard

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.smartkeyboard.dictionary.DictionaryDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DictionaryMigrationTest {

    @Test
    fun migration1To2AddsDisplayWordAndPreservesExistingRows() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_1_2_test.db"
        context.deleteDatabase(dbName)
        var helper: SupportSQLiteOpenHelper? = null
        try {
            val callback = object : SupportSQLiteOpenHelper.Callback(1) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS words (" +
                            "word TEXT NOT NULL, " +
                            "count INTEGER NOT NULL, " +
                            "lastUsed INTEGER NOT NULL, " +
                            "PRIMARY KEY(word))"
                    )
                    db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_words_word ON words (word)")
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS bigrams (" +
                            "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "prev TEXT NOT NULL, " +
                            "next TEXT NOT NULL, " +
                            "count INTEGER NOT NULL)"
                    )
                    db.execSQL("INSERT INTO words (word, count, lastUsed) VALUES ('سلام', 5, 42)")
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            }
            helper = FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration.builder(context)
                    .name(dbName)
                    .callback(callback)
                    .build()
            )
            val db = helper.writableDatabase
            DictionaryDatabase.MIGRATION_1_2.migrate(db)

            val columns = mutableSetOf<String>()
            db.query("PRAGMA table_info(words)").use { cursor ->
                val nameIndex = cursor.getColumnIndexOrThrow("name")
                while (cursor.moveToNext()) {
                    columns.add(cursor.getString(nameIndex))
                }
            }
            assertTrue("displayWord column must exist after migration", "displayWord" in columns)

            db.query("SELECT word, count, lastUsed, displayWord FROM words WHERE word = 'سلام'")
                .use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    assertEquals("سلام", cursor.getString(0))
                    assertEquals(5, cursor.getInt(1))
                    assertEquals(42L, cursor.getLong(2))
                    assertEquals("", cursor.getString(3))
                }
        } finally {
            helper?.close()
            context.deleteDatabase(dbName)
        }
    }
}
