package com.example.smartkeyboard.dictionary

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import android.content.Context

/**
 * كيانات القاموس المحلي — المرحلة الثالثة (§4 / §3.5):
 * Room/SQLite للاستشارات المتوقعة دون اتصال.
 */

@Entity(tableName = "words", indices = [Index(value = ["word"], unique = true)])
data class WordEntity(
    @PrimaryKey val word: String,
    val count: Int = 1,
    val lastUsed: Long = 0L,
    /** Original user spelling for display; word remains the normalized search key. */
    @ColumnInfo(defaultValue = "''") val displayWord: String = ""
)

@Entity(
    tableName = "bigrams",
    indices = [Index(value = ["prev"]), Index(value = ["prev", "next"], unique = true)]
)
data class BigramEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val prev: String,
    val next: String,
    val count: Int = 1
)

/** Projection returned by a single JOIN query to avoid N+1 word lookups. */
data class NextWordCandidate(
    val word: String,
    val displayWord: String,
    val count: Int
)

@Dao
interface WordDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(word: WordEntity): Long

    @Update
    suspend fun update(word: WordEntity)

    @Query("SELECT * FROM words WHERE word = :word LIMIT 1")
    suspend fun find(word: String): WordEntity?

    @Query("SELECT * FROM words ORDER BY count DESC LIMIT :limit")
    suspend fun top(limit: Int): List<WordEntity>

    @Query("SELECT * FROM words WHERE word LIKE :prefix || '%' ORDER BY count DESC LIMIT :limit")
    suspend fun byPrefix(prefix: String, limit: Int): List<WordEntity>

    @Query("SELECT COUNT(*) FROM words")
    suspend fun count(): Int

    @Query("SELECT * FROM words ORDER BY word LIMIT :limit")
    suspend fun snapshot(limit: Int): List<WordEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(words: List<WordEntity>)

    @Query("DELETE FROM words")
    suspend fun clear()

    @Query("UPDATE words SET count = count + 1, lastUsed = :now, displayWord = :displayWord WHERE word = :word")
    suspend fun increment(word: String, displayWord: String, now: Long)

    /** Import changes spelling/recency but never inflates a word's learned frequency. */
    @Query("UPDATE words SET lastUsed = :now, displayWord = :displayWord WHERE word = :word")
    suspend fun updateImportedDisplay(word: String, displayWord: String, now: Long)

    /** Removes the least-frequent, oldest words to bound local database growth. */
    @Query(
        "DELETE FROM words WHERE word IN (" +
            "SELECT word FROM words ORDER BY count ASC, lastUsed ASC LIMIT :excess)"
    )
    suspend fun pruneLowest(excess: Int)
}

@Dao
interface BigramDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(bigram: BigramEntity): Long

    @Query("UPDATE bigrams SET count = count + 1 WHERE prev = :prev AND next = :next")
    suspend fun increment(prev: String, next: String)

    @Query("SELECT * FROM bigrams WHERE prev = :prev ORDER BY count DESC LIMIT :limit")
    suspend fun topNext(prev: String, limit: Int): List<BigramEntity>

    @Query(
        "SELECT b.next AS word, COALESCE(NULLIF(w.displayWord, ''), b.next) AS displayWord, b.count AS count " +
            "FROM bigrams b LEFT JOIN words w ON w.word = b.next " +
            "WHERE b.prev = :prev " +
            "ORDER BY b.count DESC, b.next ASC " +
            "LIMIT :limit"
    )
    suspend fun topNextWithDisplay(prev: String, limit: Int): List<NextWordCandidate>

    @Query("SELECT * FROM bigrams ORDER BY id LIMIT :limit")
    suspend fun snapshot(limit: Int): List<BigramEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(bigrams: List<BigramEntity>)

    @Query("DELETE FROM bigrams")
    suspend fun clear()

    @Query(
        "DELETE FROM bigrams WHERE prev NOT IN (SELECT word FROM words) " +
            "OR next NOT IN (SELECT word FROM words)"
    )
    suspend fun pruneOrphans()
}

@Database(
    entities = [WordEntity::class, BigramEntity::class],
    version = 2,
    exportSchema = false
)
abstract class DictionaryDatabase : RoomDatabase() {
    abstract fun wordDao(): WordDao
    abstract fun bigramDao(): BigramDao

    companion object {
        @Volatile
        private var instance: DictionaryDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE words ADD COLUMN displayWord TEXT NOT NULL DEFAULT ''")
            }
        }

        fun get(context: Context): DictionaryDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    DictionaryDatabase::class.java,
                    "smart_keyboard_dictionary.db"
                ).addMigrations(MIGRATION_1_2).build().also { instance = it }
            }
    }
}
