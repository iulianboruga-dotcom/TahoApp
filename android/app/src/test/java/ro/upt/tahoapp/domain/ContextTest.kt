package ro.upt.tahoapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ro.upt.tahoapp.domain.context.DayTimeline
import ro.upt.tahoapp.domain.context.PlaceKinds
import ro.upt.tahoapp.domain.context.PlaceMatcher
import ro.upt.tahoapp.domain.context.PlaceRef
import ro.upt.tahoapp.domain.context.SprintAuto
import ro.upt.tahoapp.domain.detection.MinuteTracker
import ro.upt.tahoapp.domain.model.DriverStatus
import kotlin.math.sin

/** Motocicleta, acasa, ziua povestita, modul 0–100 permanent. */
class ContextTest {

    private val t0 = 1_800_000_000_000L - (1_800_000_000_000L % 60_000)
    private val home = PlaceRef("Acasa", PlaceKinds.HOME, 28.39097, -16.50540)
    private val depot = PlaceRef("Almacen Central", PlaceKinds.TRUCK_PARKING, 28.38240, -16.57260)
    private val places = listOf(home, depot)

    // ------------------------------------------------------------ locuri

    @Test
    fun `locul cel mai apropiat in raza`() {
        assertEquals("Acasa", PlaceMatcher.nearest(28.3910, -16.5055, places)?.name)
        assertNull(PlaceMatcher.nearest(28.3600, -16.5300, places))
        assertTrue(PlaceMatcher.isAt(PlaceKinds.HOME, 28.3915, -16.5054, places))       // ~60 m
    }

    // ------------------------------------------------------------ detectarea

    /** Deplasare la 50 km/h, rotatia pe secunda data de [rot]. */
    private fun ride(tr: MinuteTracker, seconds: Int, atHome: Boolean = false, rot: (Int) -> Double) {
        var m = 0.0
        for (s in 0 until seconds) {
            m += 50 / 3.6
            tr.onSample(t0 + s * 1000L, 28.20 + m / 111_320.0, -16.50, 50.0, 5.0)
            tr.onRotation(t0 + s * 1000L + 500, rot(s))
            if (atHome) tr.onAtHome(t0 + s * 1000L)
        }
    }

    private fun run(tr: MinuteTracker, until: Int): List<MinuteTracker.Transition> {
        val out = mutableListOf<MinuteTracker.Transition>()
        var s = 0
        while (s <= until) { out += tr.onTick(t0 + s * 1000L); s += 30 }
        return out
    }

    @Test
    fun `motocicleta nu e condus si se anunta o singura data`() {
        val tr = MinuteTracker()
        ride(tr, 900) { 0.15 + 0.05 * sin(it.toDouble()) }       // rotatia nu scade sub 0,1 rad/s
        assertTrue(run(tr, 1000).isEmpty())
        assertEquals(DriverStatus.REST, tr.state)
        assertEquals(t0 + 60_000, tr.takeMotoStart())   // primul minut cu date nu se decide (nu are vecin inainte)
        assertNull(tr.takeMotoStart())
    }

    @Test
    fun `camionul la viraje ramane condus`() {
        val tr = MinuteTracker()
        // Virajele dau varfuri de 0,3 rad/s, dar majoritatea secundelor sunt linistite.
        ride(tr, 900) { if (it % 20 < 4) 0.30 else 0.02 }
        assertEquals(DriverStatus.DRIVING, run(tr, 1000).first().newState)
        assertNull(tr.takeMotoStart())
    }

    @Test
    fun `acasa nu se conduce`() {
        val tr = MinuteTracker()
        ride(tr, 600, atHome = true) { 0.03 }
        assertTrue(run(tr, 700).isEmpty())
    }

    // ------------------------------------------------------------ 0–100 permanent

    @Test
    fun `modul permanent prinde accelerarile si franarile la rand`() {
        val auto = SprintAuto()
        val found = mutableListOf<String>()
        var t = 0L
        fun feed(v: Double) { auto.onSpeed(t0 + t, v, 5.0).forEach { found += it.mode.name }; t += 1000 }
        repeat(3) { feed(0.0) }
        for (k in 1..10) feed(minOf(120.0, k * 12.0))     // 0–120 in 10 s
        repeat(5) { feed(120.0) }
        for (v in listOf(95.0, 65.0, 35.0, 8.0, 0.0, 0.0)) feed(v)   // franare pana la oprire
        repeat(3) { feed(0.0) }
        for (k in 1..6) feed(k * 9.0)                       // a doua plecare, pana la 54
        for (v in listOf(40.0, 20.0, 0.0)) feed(v)
        assertEquals(listOf("ACCELERATION", "BRAKING", "ACCELERATION"), found)
    }

    // ------------------------------------------------------------ ziua povestita

    @Test
    fun `ziua - moto de acasa la camion, camion, inapoi`() {
        val pts = mutableListOf<DayTimeline.Point>()
        val rot = mutableListOf<DayTimeline.Rotation>()
        fun stayAt(p: PlaceRef, from: Int, to: Int) {
            for (s in from until to step 5) pts += DayTimeline.Point(t0 + s * 1000L, p.lat, p.lon, 0.0, 8.0)
            for (s in from until to) rot += DayTimeline.Rotation(t0 + s * 1000L, 0.0008)
        }
        fun go(a: PlaceRef, b: PlaceRef, from: Int, to: Int, radS: Double) {
            for (s in from until to step 2) {
                val f = (s - from).toDouble() / (to - from)
                pts += DayTimeline.Point(t0 + s * 1000L, a.lat + f * (b.lat - a.lat), a.lon + f * (b.lon - a.lon), 50.0, 4.0)
            }
            for (s in from until to) rot += DayTimeline.Rotation(t0 + s * 1000L, radS)
        }
        stayAt(home, 0, 1800)
        go(home, depot, 1800, 2400, 0.20)          // 10 min cu motocicleta
        stayAt(depot, 2400, 3000)
        go(depot, home, 3000, 3900, 0.03)          // 15 min cu camionul (traseu inchipuit)
        stayAt(home, 3900, 4800)
        val marks = listOf(DayTimeline.Mark(t0 + 1830_000, DayTimeline.VehicleKind.MOTO, "600", null))
        val segs = DayTimeline.build(t0, t0 + 4800_000, pts, rot, places, marks, emptyList())
        val kinds = segs.map { s ->
            when (s) {
                is DayTimeline.Stay -> "STAT ${s.place?.name}"
                is DayTimeline.Trip -> "${s.vehicle} ${s.label} ${s.from?.name}>${s.to?.name}"
                is DayTimeline.NoSignal -> "GOL"
            }
        }
        assertEquals(
            listOf("STAT Acasa", "MOTO 600 Acasa>Almacen Central", "STAT Almacen Central",
                "TRUCK null Almacen Central>Acasa", "STAT Acasa"),
            kinds
        )
        val moto = segs[1] as DayTimeline.Trip
        assertEquals(6.6, moto.distanceKm, 0.5)
    }

    @Test
    fun `un salt GPS cu telefonul pe masa nu e o cursa`() {
        val pts = mutableListOf<DayTimeline.Point>()
        val rot = mutableListOf<DayTimeline.Rotation>()
        for (s in 0 until 3600 step 5) {
            val away = s in 1200 until 1440
            pts += DayTimeline.Point(t0 + s * 1000L, home.lat + if (away) 0.0008 else 0.0, home.lon, if (s == 1200) 12.0 else 0.0, 20.0)
        }
        for (s in 0 until 3600) rot += DayTimeline.Rotation(t0 + s * 1000L, 0.0008)
        val segs = DayTimeline.build(t0, t0 + 3600_000, pts, rot, places, emptyList(), emptyList())
        assertEquals(1, segs.size)
        assertEquals("Acasa", (segs[0] as DayTimeline.Stay).place?.name)
    }

    // ------------------------------------------------------------ vehiculul si timpul de lucru

    private fun trip(start: Int, end: Int, share: Double?, vmax: Double, from: PlaceRef?, to: PlaceRef?) = DayTimeline.Trip(
        start = t0 + start * 60_000L, end = t0 + end * 60_000L, vehicle = DayTimeline.VehicleKind.UNKNOWN,
        label = null, odometerKm = null, from = from, to = to, distanceKm = 10.0, maxSpeedKmh = vmax, motoShare = share
    )

    @Test
    fun `vehiculul dedus cu scor`() {
        val moto = DayTimeline.decideVehicle(trip(0, 10, 0.9, 110.0, home, depot), emptyList(), emptyList())
        assertEquals(DayTimeline.VehicleKind.MOTO, moto.vehicle)
        assertEquals(90, moto.score)
        val truck = DayTimeline.decideVehicle(trip(20, 60, 0.0, 88.0, depot, null), emptyList(), emptyList())
        assertEquals(DayTimeline.VehicleKind.TRUCK, truck.vehicle)
        assertEquals(99, truck.score)
        // Masina nu se deduce niciodata, nici cu varfuri de viteza din GPS.
        val fast = DayTimeline.decideVehicle(trip(20, 60, 0.05, 118.0, home, null), emptyList(), emptyList())
        assertEquals(DayTimeline.VehicleKind.TRUCK, fast.vehicle)
        assertEquals(95, fast.score)
        assertTrue(!fast.confirmed)
    }

    @Test
    fun `confirmarea bate deducerea`() {
        val t = trip(20, 60, 0.9, 80.0, depot, null)
        val c = listOf(DayTimeline.Confirmation(t0 + 40 * 60_000L, DayTimeline.VehicleKind.CAR, "Masina 1"))
        val r = DayTimeline.decideVehicle(t, emptyList(), c)
        assertEquals(DayTimeline.VehicleKind.CAR, r.vehicle)
        assertEquals("Masina 1", r.label)
        assertEquals(100, r.score)
        assertTrue(r.confirmed)
    }

    @Test
    fun `la lucru de la sosirea la camion pana la plecarea spre casa`() {
        fun v(t: DayTimeline.Trip, k: DayTimeline.VehicleKind) = t.copy(vehicle = k)
        val segs = listOf(
            v(trip(400, 410, 0.9, 90.0, home, depot), DayTimeline.VehicleKind.MOTO),     // 06:40–06:50
            v(trip(420, 480, 0.0, 85.0, depot, null), DayTimeline.VehicleKind.TRUCK),
            v(trip(600, 700, 0.0, 85.0, null, depot), DayTimeline.VehicleKind.TRUCK),
            v(trip(1110, 1120, 0.9, 90.0, depot, home), DayTimeline.VehicleKind.MOTO)    // 18:30
        )
        assertEquals(t0 + 410 * 60_000L to t0 + 1110 * 60_000L, DayTimeline.workSpan(segs))
        assertNull(DayTimeline.workSpan(listOf(segs[0], segs[3])))
        // inca la lucru: pana acum
        val now = t0 + 900 * 60_000L
        val atDepot = DayTimeline.Stay(t0 + 700 * 60_000L, now, depot, depot.lat, depot.lon, emptyMap())
        assertEquals(t0 + 410 * 60_000L to now, DayTimeline.workSpan(segs.take(3) + atDepot, now))
    }


    @Test
    fun `ziua pana la acum, cu minutul curent incomplet, nu cade`() {
        val pts = (0 until 600).map { DayTimeline.Point(t0 + it * 1000L, home.lat, home.lon, 0.0, 8.0) }
        val segs = DayTimeline.build(t0, t0 + 599_500, pts, emptyList(), places, emptyList(), emptyList())
        assertEquals(1, segs.size)
    }

}
