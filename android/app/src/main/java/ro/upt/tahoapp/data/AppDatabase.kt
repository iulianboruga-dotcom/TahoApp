package ro.upt.tahoapp.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [Segment::class, LocationPoint::class],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun segmentDao(): SegmentDao
    abstract fun locationPointDao(): LocationPointDao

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
