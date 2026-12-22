package ap.panini.procrastaint.data.network

import ap.panini.procrastaint.data.network.api.GoogleCalendarApi
import ap.panini.procrastaint.data.network.api.createGoogleCalendarApi
import ap.panini.procrastaint.data.repositories.PreferenceRepository
import de.jensklingenberg.ktorfit.converter.FlowConverterFactory
import de.jensklingenberg.ktorfit.ktorfit
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.DefaultRequest
import io.ktor.client.plugins.auth.Auth
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.header
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json

private val googleJson = Json {
    encodeDefaults = true
    // all-day events must not send "dateTime": null
    explicitNulls = false
    isLenient = true
    ignoreUnknownKeys = true
}

private fun httpClientOn(engine: HttpClientEngine?, block: HttpClientConfig<*>.() -> Unit) =
    if (engine == null) HttpClient(block) else HttpClient(engine, block)

/**
 * The client used for every Google Calendar call.
 *
 * Error statuses throw a [io.ktor.client.plugins.ResponseException], so a failed call can never look like a success.
 *
 * @param engine only for tests; the platform engine is used when null
 * @param clientId only for tests; the app's OAuth client id
 */
internal fun createGoogleHttpClient(
    preferenceRepository: PreferenceRepository,
    engine: HttpClientEngine? = null,
    clientId: () -> String = ::getGoogleId,
): HttpClient {
    val refreshClient = httpClientOn(engine) {
        expectSuccess = true
        install(ContentNegotiation) { json(googleJson) }
    }

    return httpClientOn(engine) {
        expectSuccess = true

        install(Auth) {
            with(GoogleAuth) {
                auth(preferenceRepository, refreshClient, clientId)
            }
        }

//        install(Logging) {
//            logger = object : Logger {
//                override fun log(message: String) {
//                    println(message)
//                }
//            }
//            level = LogLevel.ALL
//        }

        install(DefaultRequest) {
            header(HttpHeaders.ContentType, ContentType.Application.Json)
        }

        install(ContentNegotiation) { json(googleJson) }
    }
}

internal fun googleCalendarApi(client: HttpClient): GoogleCalendarApi =
    ktorfit {
        converterFactories(FlowConverterFactory())
        baseUrl(GoogleCalendarApi.BASE_URL)
        httpClient(client)
    }.createGoogleCalendarApi()
