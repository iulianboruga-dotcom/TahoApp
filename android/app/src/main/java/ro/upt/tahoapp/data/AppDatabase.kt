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
    entities = [LocationPoint::class, EventEntity::class, SensorSecondRow::class, Place::class, VehicleMark::class],
    version = 7,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun locationPointDao(): LocationPointDao

    /** Jurnalul de evenimente — sursa de adevar, conform deciziei DA-7. */
    abstract fun eventDao(): EventDao

    abstract fun sensorSecondDao(): SensorSecondDao

    abstract fun placeDao(): PlaceDao

    abstract fun vehicleMarkDao(): VehicleMarkDao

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

        /**
         * Versiunea 6: agregatele de senzori si locurile salvate — doua tabele noi.
         *
         * SQL-ul trebuie sa reproduca exact schema pe care Room o genereaza din
         * [SensorSecondRow] si [Place]: aceleasi tipuri, aceleasi NOT NULL, acelasi
         * nume de index. Altfel aplicatia se opreste la prima deschidere.
         */
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `sensor_seconds` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `timeUtc` INTEGER NOT NULL, " +
                        "`accSamples` INTEGER NOT NULL, `axRms` REAL, `ayRms` REAL, `azRms` REAL, " +
                        "`axVar` REAL, `ayVar` REAL, `azVar` REAL, `accMagMean` REAL, `accMagMin` REAL, " +
                        "`accMagMax` REAL, `gyroSamples` INTEGER NOT NULL, `gxRms` REAL, `gyRms` REAL, `gzRms` REAL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_sensor_seconds_timeUtc` ON `sensor_seconds` (`timeUtc`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `places` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `kind` TEXT NOT NULL, " +
                        "`latitude` REAL NOT NULL, `longitude` REAL NOT NULL, `accuracyM` REAL NOT NULL, " +
                        "`createdUtc` INTEGER NOT NULL)"
                )
            }
        }

        /**
         * Versiunea 7: alegerile de vehicul (motocicleta, camion cu matricula si km),
         * pentru meniul Ziua. Un tabel nou, cu indexul pe moment.
         */
        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `vehicle_marks` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `timeUtc` INTEGER NOT NULL, " +
                        "`kind` TEXT NOT NULL, `label` TEXT NOT NULL, `odometerKm` INTEGER)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_vehicle_marks_timeUtc` ON `vehicle_marks` (`timeUtc`)")
            }
        }

        /** Migrarile aplicate in ordine, de la versiunea instalata la cea curenta. */
        private val MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)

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
