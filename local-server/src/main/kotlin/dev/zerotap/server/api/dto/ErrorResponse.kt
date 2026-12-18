package dev.zerotap.server.api.dto

import kotlinx.serialization.Serializable

@Serializable
data class ErrorResponse(val error: String, val message: String)
