package dev.zerotap.server.domain.model

data class User(val userId: String, val username: String, val passwordSha256: String)
