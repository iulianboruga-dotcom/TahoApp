package ro.upt.tahoapp.export

import java.util.Locale

/**
 * Locurile salvate, ca fisier KML.
 *
 * KML este formatul pe care il importa direct Google My Maps (Creeaza o harta
 * noua -> Importa) si Google Earth; fiecare loc devine un marcaj cu numele si
 * tipul lui. Pentru un singur loc, aplicatia deschide direct Google Maps.
 *
 * Clasa nu depinde de Android, deci poate fi testata unitar.
 */
object PlacesKml {

    data class Item(val name: String, val kind: String, val latitude: Double, val longitude: Double)

    fun build(items: List<Item>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<kml xmlns=\"http://www.opengis.net/kml/2.2\">\n<Document>\n<name>TahoApp - locuri salvate</name>\n")
        items.forEach { p ->
            append("<Placemark>")
            append("<name>").append(escape(p.name)).append("</name>")
            append("<description>").append(escape(p.kind)).append("</description>")
            // KML scrie longitudinea inaintea latitudinii.
            append("<Point><coordinates>")
            append(String.format(Locale.US, "%.6f,%.6f,0", p.longitude, p.latitude))
            append("</coordinates></Point></Placemark>\n")
        }
        append("</Document>\n</kml>\n")
    }

    /** Adresa Google Maps care deschide locul, in aplicatie sau in browser. */
    fun mapsUrl(latitude: Double, longitude: Double): String =
        String.format(Locale.US, "https://www.google.com/maps/search/?api=1&query=%.6f,%.6f", latitude, longitude)

    private fun escape(s: String) = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
