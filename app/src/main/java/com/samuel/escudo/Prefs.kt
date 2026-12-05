package com.samuel.escudo

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.provider.Settings
import java.security.MessageDigest
import java.time.LocalTime
import java.time.ZoneId

/** Ajustes guardados en el celular. Nada se envía a ningún servidor. */
object Prefs {
    fun get(ctx: Context): SharedPreferences =
        ctx.createDeviceProtectedStorageContext().getSharedPreferences("escudo", Context.MODE_PRIVATE)

    fun flag(ctx: Context, key: String): Boolean = get(ctx).getBoolean(key, false)
    fun setFlag(ctx: Context, key: String, v: Boolean) = get(ctx).edit().putBoolean(key, v).apply()
}

/**
 * Compromiso de N días. Cuenta el tiempo con el reloj interno del celular (no con la hora que
 * se puede cambiar en Ajustes). El tiempo con el celular apagado NO cuenta: así se alarga, nunca se acorta.
 */
object Commit {
    const val HOUR = 60 * 60_000L
    const val DAY = 24 * HOUR

    private fun bootCount(ctx: Context): Int =
        try { Settings.Global.getInt(ctx.contentResolver, Settings.Global.BOOT_COUNT, -1) } catch (e: Exception) { -1 }

    /** Actualiza los contadores. Se llama a menudo (al abrir la app y desde el servicio de accesibilidad). */
    fun tick(ctx: Context) {
        val p = Prefs.get(ctx)
        if (!p.getBoolean("c_active", false)) return
        val now = SystemClock.elapsedRealtime()
        val boot = bootCount(ctx)
        val lastBoot = p.getInt("c_boot", -2)
        val last = p.getLong("c_last", now)
        val sameBoot = (boot == lastBoot) && now >= last
        val delta = if (sameBoot) now - last else 0L
        var rem = p.getLong("c_rem", 0L) - delta
        var exitRem = p.getLong("c_exit_rem", -1L)
        if (exitRem >= 0) exitRem = (exitRem - delta).coerceAtLeast(0L)
        if (rem <= 0L || exitRem == 0L) {
            end(ctx)
            return
        }
        p.edit()
            .putLong("c_rem", rem)
            .putLong("c_exit_rem", exitRem)
            .putLong("c_last", now)
            .putInt("c_boot", boot)
            .commit()
    }

    fun isActive(ctx: Context): Boolean {
        tick(ctx)
        return Prefs.get(ctx).getBoolean("c_active", false)
    }

    fun remaining(ctx: Context): Long = Prefs.get(ctx).getLong("c_rem", 0L).coerceAtLeast(0L)
    fun exitRemaining(ctx: Context): Long = Prefs.get(ctx).getLong("c_exit_rem", -1L)
    fun total(ctx: Context): Long = Prefs.get(ctx).getLong("c_total", 0L)

    fun start(ctx: Context, durationMs: Long, friendCode: String?) {
        val code = friendCode?.trim().orEmpty()
        Prefs.get(ctx).edit()
            .putBoolean("c_active", true)
            .putLong("c_total", durationMs)
            .putLong("c_rem", durationMs)
            .putLong("c_exit_rem", -1L)
            .putLong("c_last", SystemClock.elapsedRealtime())
            .putInt("c_boot", bootCount(ctx))
            .putString("c_code", if (code.isEmpty()) "" else sha(code))
            .commit()
    }

    /** Espera antes de poder salir: 5 min en la prueba de 1 hora, 24 h en 7 días, 48 h en 30 días. */
    fun exitWait(ctx: Context): Long = when {
        total(ctx) <= HOUR -> 5 * 60_000L
        total(ctx) <= 7 * DAY -> DAY
        else -> 2 * DAY
    }

    fun requestExit(ctx: Context) {
        tick(ctx)
        if (exitRemaining(ctx) < 0) Prefs.get(ctx).edit().putLong("c_exit_rem", exitWait(ctx)).commit()
    }

    fun cancelExit(ctx: Context) {
        tick(ctx)
        Prefs.get(ctx).edit().putLong("c_exit_rem", -1L).commit()
    }

    fun hasFriendCode(ctx: Context): Boolean = Prefs.get(ctx).getString("c_code", "").orEmpty().isNotEmpty()

    fun tryFriendCode(ctx: Context, code: String): Boolean {
        val saved = Prefs.get(ctx).getString("c_code", "").orEmpty()
        if (saved.isEmpty() || sha(code.trim()) != saved) return false
        end(ctx)
        return true
    }

    private fun end(ctx: Context) {
        Prefs.get(ctx).edit()
            .putBoolean("c_active", false)
            .putLong("c_rem", 0L)
            .putLong("c_exit_rem", -1L)
            .putString("c_code", "")
            .commit()
    }

    private fun sha(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    /** "29 d 23 h 10 min" */
    fun format(ms: Long): String {
        val totalMin = (ms / 60_000L).coerceAtLeast(0L)
        val d = totalMin / (24 * 60)
        val h = (totalMin % (24 * 60)) / 60
        val m = totalMin % 60
        return when {
            d > 0 -> "$d d $h h $m min"
            h > 0 -> "$h h $m min"
            else -> "$m min"
        }
    }
}

/** Horario en que se bloquean las redes sociales. */
object Schedule {
    fun enabled(ctx: Context) = Prefs.get(ctx).getBoolean("s_on", false)
    fun startMin(ctx: Context) = Prefs.get(ctx).getInt("s_start", 22 * 60)
    fun endMin(ctx: Context) = Prefs.get(ctx).getInt("s_end", 6 * 60)

    fun save(ctx: Context, on: Boolean, start: Int, end: Int) {
        Prefs.get(ctx).edit().putBoolean("s_on", on).putInt("s_start", start).putInt("s_end", end).apply()
    }

    /** true si ahora mismo están bloqueadas las redes sociales. Funciona aunque el horario cruce la medianoche. */
    fun blockedNow(ctx: Context): Boolean {
        if (!enabled(ctx)) return false
        val now = LocalTime.now(ZoneId.systemDefault())
        val m = now.hour * 60 + now.minute
        val s = startMin(ctx)
        val e = endMin(ctx)
        return if (s == e) true else if (s < e) m in s until e else (m >= s || m < e)
    }

    fun hm(min: Int): String {
        val h = min / 60
        val mm = min % 60
        val h12 = if (h % 12 == 0) 12 else h % 12
        return String.format("%d:%02d %s", h12, mm, if (h < 12) "a. m." else "p. m.")
    }
}

/** Listas de bloqueo. Todo se revisa dentro del celular. */
object Lists {
    // Filtro de internet SIN VPN: el "DNS privado" de Android apunta al filtro para adultos de CleanBrowsing.
    // Bloquea páginas para adultos y fuerza la búsqueda segura de Google y Bing.
    // No pone YouTube en "modo restringido": YouTube y TikTok funcionan normal para trabajar.
    const val PRIVATE_DNS_HOST = "adult-filter-dns.cleanbrowsing.org"
    // Opción 2: bloquea anuncios Y contenido para adultos (pero pone YouTube en modo restringido).
    const val PRIVATE_DNS_ADS = "family.adguard-dns.com"
    /** DNS privados que Escudo acepta: todos bloquean contenido para adultos. */
    val ALLOWED_DNS = setOf(PRIVATE_DNS_HOST, PRIVATE_DNS_ADS, "family-filter-dns.cleanbrowsing.org")

    /** Palabras que delatan contenido para adultos en dominios, direcciones web y nombres de apps. */
    val ADULT_WORDS = listOf(
        "porn", "xvideos", "xnxx", "xhamster", "redtube", "youporn", "onlyfans", "brazzers",
        "hentai", "chaturbate", "stripchat", "camsoda", "bongacams", "livejasmin", "rule34",
        "spankbang", "eporner", "xxx", "nsfw", "tube8", "fapello", "erome", "motherless", "beeg",
        // Búsquedas en español e inglés (sin tildes: el texto se normaliza antes de revisar)
        "sexo", "desnud", "nudes", "tetas", "milf", "fansly", "erotic", "camgirl", "webcam sex", "sex cam",
        "follando", "mamada", "cachonda", "hot nude", "naked"
    )

    /** Apps donde se revisa lo que escribes en el buscador. YouTube y TikTok no están: son para trabajar. */
    val SEARCH_APPS = setOf(
        "com.android.chrome", "com.chrome.beta", "com.chrome.dev", "com.sec.android.app.sbrowser",
        "org.mozilla.firefox", "com.brave.browser", "com.microsoft.emmx", "com.opera.browser",
        "com.opera.mini.native", "com.opera.gx", "com.duckduckgo.mobile.android", "com.UCMobile.intl",
        "com.kiwibrowser.browser", "com.vivaldi.browser", "com.mi.globalbrowser",
        "com.google.android.googlequicksearchbox", "com.facebook.katana", "com.facebook.lite"
    )

    /** Servidores de "DNS seguro" que permitirían saltarse el filtro desde el navegador. */
    val DOH_HOSTS = setOf(
        "dns.google", "dns.google.com", "cloudflare-dns.com", "mozilla.cloudflare-dns.com",
        "chrome.cloudflare-dns.com", "one.one.one.one", "1dot1dot1dot1.cloudflare-dns.com",
        "doh.opendns.com", "dns.quad9.net", "dns9.quad9.net", "dns10.quad9.net", "dns11.quad9.net",
        "dns.adguard-dns.com", "dns.adguard.com", "unfiltered.adguard-dns.com", "dns.nextdns.io",
        "doh.mullvad.net", "dns.mullvad.net", "freedns.controld.com", "dns.controld.com", "doh.dns.sb",
        "use-application-dns.net"   // le dice a Firefox que no active su DNS propio
    )


    val SOCIAL_PACKAGES = setOf(
        // TikTok y YouTube NO están aquí: se usan para trabajar.
        "com.instagram.android",
        "com.facebook.katana", "com.facebook.lite", "com.twitter.android", "com.snapchat.android",
        "com.instagram.barcelona", "com.reddit.frontpage", "com.pinterest"
    )

    val SOCIAL_DOMAINS = listOf(
        "instagram.com", "facebook.com", "x.com", "twitter.com",
        "snapchat.com", "threads.net", "reddit.com", "pinterest.com"
    )

    /** Barras de direcciones de los navegadores más comunes. */
    val URL_BAR_IDS = mapOf(
        "com.android.chrome" to "com.android.chrome:id/url_bar",
        "com.sec.android.app.sbrowser" to "com.sec.android.app.sbrowser:id/location_bar_edit_text",
        "org.mozilla.firefox" to "org.mozilla.firefox:id/mozac_browser_toolbar_url_view",
        "com.brave.browser" to "com.brave.browser:id/url_bar",
        "com.microsoft.emmx" to "com.microsoft.emmx:id/url_bar",
        "com.opera.browser" to "com.opera.browser:id/url_field"
    )

    fun hasAdultWord(text: String): Boolean {
        val t = java.text.Normalizer.normalize(text.lowercase(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")      // quita tildes: "erótico" -> "erotico"
            .replace('+', ' ').replace("%20", " ") // búsquedas en la dirección web: "q=sexo+gratis"
        return ADULT_WORDS.any { t.contains(it) }
    }

    private fun matchesDomain(name: String, domain: String) = name == domain || name.endsWith(".$domain")

    fun isDoh(name: String) = DOH_HOSTS.any { matchesDomain(name, it) }

    fun isSocial(name: String) = SOCIAL_DOMAINS.any { matchesDomain(name, it) }

    /** true si la dirección escrita en el navegador es de una red social bloqueada por horario. */
    fun isSocialUrl(url: String): Boolean {
        val host = url.lowercase().removePrefix("https://").removePrefix("http://").substringBefore('/').substringBefore(':')
        return isSocial(host)
    }
}

/** Revisa si el DNS privado del sistema está puesto en el filtro de Escudo. */
object PrivateDns {
    fun ok(ctx: Context): Boolean {
        val mode = try { Settings.Global.getString(ctx.contentResolver, "private_dns_mode") } catch (e: Exception) { null }
        val host = try { Settings.Global.getString(ctx.contentResolver, "private_dns_specifier") } catch (e: Exception) { null }
        return mode == "hostname" && host?.trim()?.lowercase() in Lists.ALLOWED_DNS
    }
}
