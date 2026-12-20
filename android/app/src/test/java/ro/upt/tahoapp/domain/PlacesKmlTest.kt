package ro.upt.tahoapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ro.upt.tahoapp.export.PlacesKml

class PlacesKmlTest {

    @Test
    fun `coordonatele se scriu longitudine apoi latitudine, cu punct`() {
        val kml = PlacesKml.build(listOf(PlacesKml.Item("Parcare IVECO", "PARCARE", 28.390953, -16.505385)))
        assertTrue(kml.contains("<coordinates>-16.505385,28.390953,0</coordinates>"))
        assertTrue(kml.contains("<name>Parcare IVECO</name>"))
    }

    @Test
    fun `caracterele speciale din nume nu strica fisierul`() {
        val kml = PlacesKml.build(listOf(PlacesKml.Item("Depozit <A&B>", "DEPOZIT", 1.0, 2.0)))
        assertTrue(kml.contains("Depozit &lt;A&amp;B&gt;"))
    }

    @Test
    fun `adresa Google Maps`() {
        assertEquals(
            "https://www.google.com/maps/search/?api=1&query=28.390953,-16.505385",
            PlacesKml.mapsUrl(28.390953, -16.505385)
        )
    }
}
