package com.mathmaster.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "problems")
data class ProblemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val section: String,
    val input: String,
    val summary: String,
    val latex: String,
    val stepsText: String,
    val exact: Boolean,
    val favorite: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Dao
interface ProblemDao {
    @Insert
    suspend fun insert(problem: ProblemEntity): Long

    @Query("SELECT * FROM problems ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<ProblemEntity>>

    @Query("SELECT * FROM problems WHERE favorite = 1 ORDER BY createdAt DESC")
    fun observeFavorites(): Flow<List<ProblemEntity>>

    @Query("UPDATE problems SET favorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: Long, favorite: Boolean)

    @Query("DELETE FROM problems WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM problems")
    suspend fun clear()
}

@Database(entities = [ProblemEntity::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun problemDao(): ProblemDao
}

object DatabaseProvider {
    @Volatile
    private var instance: AppDatabase? = null

    fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
        instance ?: Room.databaseBuilder(
            context.applicationContext,
            AppDatabase::class.java,
            "mathmaster.db"
        ).build().also { instance = it }
    }
}
