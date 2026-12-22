package ap.panini.procrastaint.data.network

import ap.panini.procrastaint.data.repositories.PreferenceRepository
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.plugins.auth.AuthConfig
import io.ktor.client.plugins.auth.providers.BearerTokens
import io.ktor.client.plugins.auth.providers.bearer
import io.ktor.client.request.forms.submitForm
import io.ktor.client.statement.bodyAsText
import io.ktor.http.parameters
import kotlinx.coroutines.flow.first

internal expect fun getGoogleId(): String

internal const val GoogleTokenUrl = "https://accounts.google.com/o/oauth2/token"

/**
 * Google auth
 *
 * You need to get the initial access/refresh token yourself and create the calendar
 * when approved. this only cycles tokens assuming you have access already
 *
 * @constructor Create empty Google auth
 */
internal object GoogleAuth {
    /**
     * @param refreshClient client used to get a new access token; it must throw on error statuses
     * @param clientId the app's OAuth client id
     */
    internal fun AuthConfig.auth(
        preferenceRepository: PreferenceRepository,
        refreshClient: HttpClient,
        clientId: () -> String = ::getGoogleId,
    ) {
        bearer {
            loadTokens {
                val access =
                    preferenceRepository.getString(PreferenceRepository.GOOGLE_ACCESS_TOKEN).first()

                if (access.isBlank()) return@loadTokens null

                val refresh =
                    preferenceRepository.getString(PreferenceRepository.GOOGLE_REFRESH_TOKEN)
                        .first()

                if (refresh.isBlank()) return@loadTokens null
                BearerTokens(access, refresh)
            }

            refreshTokens {
                // read it from storage: the cached tokens can belong to an account that was logged out since
                val refresh =
                    preferenceRepository.getString(PreferenceRepository.GOOGLE_REFRESH_TOKEN).first()
                if (refresh.isBlank()) return@refreshTokens null

                val refreshTokenInfo: TokenInfo = try {
                    refreshClient.submitForm(
                        url = GoogleTokenUrl,
                        formParameters = parameters {
                            append("grant_type", "refresh_token")
                            append("client_id", clientId())
                            append("refresh_token", refresh)
                        }
                    ) { markAsRefreshTokenRequest() }.body()
                } catch (e: ClientRequestException) {
                    if (!e.response.bodyAsText().contains("invalid_grant")) throw e

                    // access was revoked, so log out instead of failing on every call from now on
                    preferenceRepository.setString(PreferenceRepository.GOOGLE_ACCESS_TOKEN)
                    preferenceRepository.setString(PreferenceRepository.GOOGLE_REFRESH_TOKEN)
                    preferenceRepository.setString(PreferenceRepository.GOOGLE_CALENDAR_ID)
                    return@refreshTokens null
                }

                val access = refreshTokenInfo.accessToken

                preferenceRepository.setString(PreferenceRepository.GOOGLE_ACCESS_TOKEN, access)
                BearerTokens(access, refresh)
            }

            sendWithoutRequest { request ->
                request.url.host == "www.googleapis.com"
            }
        }
    }
}
