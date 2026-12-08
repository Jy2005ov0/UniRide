package my.edu.utar.uniride.model

/** One message in a ride's chat. [atMs] is when it was sent. */
data class Message(val id: Long, val senderId: Long, val senderName: String, val body: String, val atMs: Long)
