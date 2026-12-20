package ro.upt.tahoapp.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import ro.upt.tahoapp.data.local.EventDao
import ro.upt.tahoapp.data.local.EventEntity

/**
 * Baza de date locala.
 *
 * ## Despre migrari
 *
 * Pana la versiunea 4 aceasta clasa folosea `fallbackToDestructiveMigration()`,
 * ceea ce insemna ca **Room stergea intreaga baza de date la fiecare schimbare
 * de schema**. Era acceptabil cat timp datele erau de test; nu mai este.
 *
 * De la versiunea 5 fiecare schimbare de schema cere o migrare scrisa explicit,
 * adaugata in [MIGRATIONS]. Regula este simpla si nu admite exceptii: **o
 * migrare nu sterge si nu rescrie date existente.** Poate adauga tabele, poate
 * adauga coloane cu valoare implicita, poate crea indecsi. Nimic altceva.
 *
 * Motivul tine de decizia DA-7: jurnalul de evenimente este o evidenta in care
 * se poate doar adauga. O migrare care ar sterge randuri ar incalca exact
 * proprietatea pentru care a fost ales jurnalul.
 *
 * Singurul caz in care baza se mai reconstruieste de la zero este retrogradarea
 * — instalarea unei versiuni mai vechi peste una mai noua. Nu exista schema
 * viitoare de pe care sa se poata migra inapoi, iar situatia apare numai in
 * dezvoltare.
 */
@Database(
    entities = [LocationPoint::class, EventEntity::class],
    version = 5,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun locationPointDao(): LocationPointDao

    /** Jurnalul de evenimente — sursa de adevar, conform deciziei DA-7. */
    abstract fun eventDao(): EventDao

    companion object {

        /**
         * Versiunea 5: modul GPS si nivelul bateriei, la fiecare pozitie.
         *
         * Doua coloane noi, cu valoare implicita. Pozitiile existente raman
         * neatinse si primesc valorile „necunoscut”: mod gol, baterie -1.
         *
         * Valorile implicite din SQL trebuie sa fie identice cu cele declarate
         * prin `@ColumnInfo(defaultValue)` in [LocationPoint]: Room compara schema
         * rezultata din migrare cu cea asteptata si opreste aplicatia la diferente.
         */
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE location_points ADD COLUMN gpsMode TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE location_points ADD COLUMN batteryPct INTEGER NOT NULL DEFAULT -1")
            }
        }

        /** Migrarile aplicate in ordine, de la versiunea instalata la cea curenta. */
        private val MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_4_5)

        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "tahoapp.db"
            )
                .addMigrations(*MIGRATIONS)
                // Numai la retrogradare. La actualizare, o schema fara migrare
                // trebuie sa opreasca aplicatia, nu sa stearga datele in tacere.
                .fallbackToDestructiveMigrationOnDowngrade()
                .build().also { instance = it }
        }
    }
}
