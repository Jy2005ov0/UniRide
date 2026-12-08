package my.edu.utar.uniride.model

/** The user's own phone number and emergency contact (all optional). */
data class Contact(val phone: String = "", val emName: String = "", val emPhone: String = "") {
    val hasEmergency get() = emName.isNotBlank() && emPhone.isNotBlank()
}
