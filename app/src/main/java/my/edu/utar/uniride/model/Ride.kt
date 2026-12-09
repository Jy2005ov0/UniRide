package my.edu.utar.uniride.model

data class Ride(
    val id: Long,
    val driverId: Long,
    val driverName: String,
    val origin: String,
    val dest: String,
    val departMs: Long,
    val seatsTotal: Int,
    val seatsLeft: Int,
    val km: Double,
    val rateCents: Int,
    val type: String,
    val rating: Double = 0.0,
    val womenOnly: Boolean = false,
    val bookingId: Long = 0L,
    val pickup: Place? = null,   // exact spots chosen on the map, when the driver set them
    val dropoff: Place? = null,
    val cancelReason: String? = null,   // set when the driver cancelled the ride (a key of Rules.CANCEL_REASONS)
    val startedMs: Long = 0L,   // when the driver confirmed the passengers were in the car, or 0
    val endedMs: Long = 0L   // when the driver ended the trip (everyone arrived), or 0
) {
    val cancelled get() = cancelReason != null
    val started get() = startedMs > 0
    val ended get() = endedMs > 0
}
