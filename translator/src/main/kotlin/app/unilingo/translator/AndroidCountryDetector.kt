package app.unilingo.translator

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.icu.util.ULocale
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.telephony.TelephonyManager
import app.unilingo.core.domain.CountryDetector
import app.unilingo.core.domain.LocatedCountry
import app.unilingo.core.model.LanguageTag
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

class AndroidCountryDetector(private val context: Context) : CountryDetector {
    override fun networkCountry(): String? =
        context.getSystemService(TelephonyManager::class.java)?.networkCountryIso?.uppercase(Locale.ROOT)?.takeIf { COUNTRY.matches(it) }

    /** Android's own language data (Unicode CLDR), so no country list to maintain. */
    override fun mainLanguage(country: String): LanguageTag? {
        val likely = ULocale.addLikelySubtags(ULocale("und_$country"))
        return LanguageTag(likely.language).takeIf { likely.language.isNotEmpty() && likely.language != "und" }
    }

    override suspend fun locationCountry(): LocatedCountry = withContext(Dispatchers.IO) {
        val manager = context.getSystemService(LocationManager::class.java)
        if (manager == null || !manager.isLocationEnabled) return@withContext LocatedCountry.SwitchedOff
        try {
            val country = withTimeoutOrNull(TIMEOUT_MS) { position(manager)?.let { countryAt(it) } }
            if (country == null) LocatedCountry.NotFound else LocatedCountry.Found(country)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // No connection, or the permission was taken away meanwhile.
            LocatedCountry.NotFound
        }
    }

    private suspend fun position(manager: LocationManager): Location? {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) return null
        val wanted = if (Build.VERSION.SDK_INT >=
            31
        ) {
            listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER)
        } else {
            listOf(LocationManager.NETWORK_PROVIDER)
        }
        val provider = wanted.firstOrNull { it in manager.allProviders && manager.isProviderEnabled(it) } ?: return null
        return suspendCancellableCoroutine { result ->
            val signal = CancellationSignal()
            result.invokeOnCancellation { signal.cancel() }
            manager.getCurrentLocation(provider, signal, context.mainExecutor) { result.resume(it) }
        }
    }

    /** The position leaves the phone here, so it is rounded to about 10 km first. */
    private suspend fun countryAt(location: Location): String? {
        if (!Geocoder.isPresent()) return null
        val latitude = (location.latitude * 10).roundToInt() / 10.0
        val longitude = (location.longitude * 10).roundToInt() / 10.0
        val geocoder = Geocoder(context, Locale.ENGLISH)
        val addresses: List<Address> = if (Build.VERSION.SDK_INT >= 33) {
            suspendCancellableCoroutine { result ->
                geocoder.getFromLocation(
                    latitude,
                    longitude,
                    1,
                    object : Geocoder.GeocodeListener {
                        override fun onGeocode(found: MutableList<Address>) = result.resume(found)

                        override fun onError(message: String?) = result.resume(emptyList())
                    }
                )
            }
        } else {
            @Suppress("DEPRECATION")
            geocoder.getFromLocation(latitude, longitude, 1).orEmpty()
        }
        return addresses.firstOrNull()?.countryCode?.uppercase(Locale.ROOT)?.takeIf { COUNTRY.matches(it) }
    }

    private companion object {
        val COUNTRY = Regex("[A-Z]{2}")
        const val TIMEOUT_MS = 20_000L
    }
}
