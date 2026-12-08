package my.edu.utar.uniride.model

/** A driver's car, shown to riders so they know what to look for. All optional. */
data class Car(val model: String = "", val colour: String = "", val plate: String = "") {
    val isSet get() = model.isNotBlank() || plate.isNotBlank()

    /** "White Perodua Myvi · AKN 4821" */
    fun describe(): String = listOf(listOf(colour, model).filter { it.isNotBlank() }.joinToString(" "), plate)
        .filter { it.isNotBlank() }.joinToString(" · ")
}
