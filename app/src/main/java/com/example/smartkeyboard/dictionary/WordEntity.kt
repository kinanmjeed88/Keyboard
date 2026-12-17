package com.example.smartkeyboard.dictionary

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
import android.content.Context

/**
 * كيانات القاموس المحلي — المرحلة الثالثة (§4 / §3.5):
 * Room/SQLite للاستشارات المتوقعة دون اتصال.
 */

@Entity(tableName = "words", indices = [Index(value = ["word"], unique = true)])
data class WordEntity(
    @PrimaryKey val word: String,
    val count: Int = 1,
    val lastUsed: Long = 0L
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

    @Query("DELETE FROM words")
    suspend fun clear()

    @Query("UPDATE words SET count = count + 1, lastUsed = :now WHERE word = :word")
    suspend fun increment(word: String, now: Long)
}

@Dao
interface BigramDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(bigram: BigramEntity): Long

    @Query("UPDATE bigrams SET count = count + 1 WHERE prev = :prev AND next = :next")
    suspend fun increment(prev: String, next: String)

    @Query("SELECT * FROM bigrams WHERE prev = :prev ORDER BY count DESC LIMIT :limit")
    suspend fun topNext(prev: String, limit: Int): List<BigramEntity>

    @Query("DELETE FROM bigrams")
    suspend fun clear()
}

@Database(
    entities = [WordEntity::class, BigramEntity::class],
    version = 1,
    exportSchema = false
)
abstract class DictionaryDatabase : RoomDatabase() {
    abstract fun wordDao(): WordDao
    abstract fun bigramDao(): BigramDao

    companion object {
        @Volatile
        private var instance: DictionaryDatabase? = null

        fun get(context: Context): DictionaryDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    DictionaryDatabase::class.java,
                    "smart_keyboard_dictionary.db"
                ).build().also { instance = it }
            }
    }
}
