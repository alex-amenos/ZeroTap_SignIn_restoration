package dev.zerotap.server.config

/** A user created at startup so there is always an account to sign in with. */
data class DemoUser(val username: String, val password: String)

data class ServerConfig(
    /** rpId announced in the WebAuthn options. */
    val rpId: String,
    val rpName: String,
    val demoUsers: List<DemoUser>,
) {
    companion object {
        const val DEFAULT_DEMO_USERS = "demo:demo"

        fun fromEnv() = ServerConfig(
            rpId = System.getenv("RP_ID") ?: "localhost",
            rpName = System.getenv("RP_NAME") ?: "ZeroTap Local Demo",
            demoUsers = parseDemoUsers(System.getenv("DEMO_USERS") ?: DEFAULT_DEMO_USERS),
        )

        /** Parses `user:password,user2:password2`. Blank or malformed entries are skipped. */
        fun parseDemoUsers(value: String): List<DemoUser> =
            value.split(',')
                .mapNotNull { entry ->
                    val parts = entry.trim().split(':', limit = 2)
                    if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                        DemoUser(parts[0].trim(), parts[1])
                    } else {
                        null
                    }
                }
    }
}
