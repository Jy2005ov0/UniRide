package my.edu.utar.uniride.model

/** Where the driver was at [atMs], while they share their live location. */
data class DriverSpot(val lat: Double, val lon: Double, val atMs: Long)
