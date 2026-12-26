package com.octopet.app.data

import io.ktor.client.HttpClient
import io.ktor.client.request.accept
import io.ktor.client.request.forms.submitForm
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.isSuccess
import io.ktor.http.parameters
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject

const val GITHUB_CLIENT_ID = "Ov23liaP6lM1pGCnQl17"
const val GITHUB_APP_SETTINGS_URL = "https://github.com/settings/connections/applications/$GITHUB_CLIENT_ID"
private const val DEVICE_SCOPE = "repo read:user read:org"

data class DeviceCodeResponse(
    val deviceCode: String,
    val userCode: String,
    val verificationUri: String,
    val expiresIn: Int,
    val interval: Int,
)

sealed class AuthPollResult {
    data class Success(val token: String) : AuthPollResult()
    data class Error(val message: String) : AuthPollResult()
    object Pending : AuthPollResult()
    object Expired : AuthPollResult()
}

suspend fun requestDeviceCode(http: HttpClient = client): ApiResult<DeviceCodeResponse> =
    try {
        val response = http.postForm(
            "https://github.com/login/device/code",
            "client_id" to GITHUB_CLIENT_ID,
            "scope" to DEVICE_SCOPE,
        )
        if (!response.status.isSuccess()) {
            ApiResult.Error("HTTP ${response.status.value}")
        } else {
            val json = Json.parseToJsonElement(response.bodyAsText()).jsonObject
            ApiResult.Success(
                DeviceCodeResponse(
                    deviceCode      = json.string("device_code"),
                    userCode        = json.string("user_code"),
                    verificationUri = json.string("verification_uri"),
                    expiresIn       = json.primitive("expires_in").int,
                    interval        = json.primitive("interval").int,
                )
            )
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        ApiResult.Error(e.message ?: "Failed to request device code")
    }

fun pollForToken(
    deviceCode: String,
    intervalSeconds: Int,
    expiresInSeconds: Int,
    http: HttpClient = client,
): Flow<AuthPollResult> = flow {
    val started = TimeSource.Monotonic.markNow()
    var interval = intervalSeconds.seconds
    while (true) {
        delay(interval)
        // Entering the code means leaving the app for the browser. iOS suspends the app then and
        // can drop a request that is in flight, so a failed poll is retried until the code expires.
        val json = try {
            Json.parseToJsonElement(
                http.postForm(
                    "https://github.com/login/oauth/access_token",
                    "client_id" to GITHUB_CLIENT_ID,
                    "device_code" to deviceCode,
                    "grant_type" to "urn:ietf:params:oauth:grant-type:device_code",
                ).bodyAsText()
            ).jsonObject
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        val token = json?.stringOrNull("access_token")
        if (token != null) {
            emit(AuthPollResult.Success(token))
            return@flow
        }
        when (json?.stringOrNull("error")) {
            null, "authorization_pending" -> emit(AuthPollResult.Pending)
            // GitHub adds 5 seconds to the interval it accepts from then on.
            "slow_down"     -> { interval += 5.seconds; emit(AuthPollResult.Pending) }
            "expired_token" -> { emit(AuthPollResult.Expired); return@flow }
            "access_denied" -> { emit(AuthPollResult.Error("Access denied")); return@flow }
            else -> {
                emit(AuthPollResult.Error(json.stringOrNull("error_description") ?: "Unknown error"))
                return@flow
            }
        }
        if (started.elapsedNow() > expiresInSeconds.seconds) {
            emit(AuthPollResult.Expired)
            return@flow
        }
    }
}

private suspend fun HttpClient.postForm(url: String, vararg fields: Pair<String, String>): HttpResponse =
    submitForm(url, parameters { fields.forEach { (name, value) -> append(name, value) } }) {
        accept(ContentType.Application.Json)
    }
