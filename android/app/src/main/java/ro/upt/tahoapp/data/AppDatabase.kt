package ro.upt.tahoapp.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import ro.upt.tahoapp.data.local.EventDao
import ro.upt.tahoapp.data.local.EventEntity

@Database(
    entities = [Segment::class, LocationPoint::class, EventEntity::class],
    version = 3,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun segmentDao(): SegmentDao
    abstract fun locationPointDao(): LocationPointDao

    /** Jurnalul de evenimente — sursa de adevar, conform deciziei DA-7. */
    abstract fun eventDao(): EventDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "tahoapp.db"
            )
                // Acceptabil cat timp datele sunt de test. Inainte de prima
                // instalare reala trebuie inlocuit cu o migrare Room propriu-zisa.
                .fallbackToDestructiveMigration()
                .build().also { instance = it }
        }
    }
}
