package dev.zerotap.server.config

data class ServerConfig(
    /** rpId announced in the WebAuthn options. */
    val rpId: String,
    val rpName: String,
) {
    companion object {
        fun fromEnv() = ServerConfig(
            rpId = System.getenv("RP_ID") ?: "localhost",
            rpName = System.getenv("RP_NAME") ?: "ZeroTap Local Demo",
        )
    }
}
