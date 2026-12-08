package my.edu.utar.uniride.model

/** A passenger asking for a ride. A driver who accepts it gets a ride with the passenger already booked. */
data class RideRequest(
    val id: Long,
    val riderId: Long,
    val riderName: String,
    val origin: String,
    val dest: String,
    val departMs: Long,
    val km: Double,
    val status: String,      // OPEN, ACCEPTED or CANCELLED
    val rideId: Long = 0L,   // the ride made when a driver accepted
    val pickup: Place? = null,   // exact spots chosen on the map, when the user set them
    val dropoff: Place? = null
)
