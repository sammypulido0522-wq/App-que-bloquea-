package com.samuel.escudo

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Filtro de internet: una "VPN" que vive solo dentro del celular.
 * Solo recibe las consultas de DNS (el "directorio" de nombres de páginas), bloquea las de contenido
 * para adultos y manda el resto a un DNS familiar. El resto del tráfico NO pasa por aquí.
 */
class FilterVpnService : VpnService() {

    companion object {
        private const val TAG = "Escudo"
        const val ACTION_STOP = "com.samuel.escudo.STOP"
        const val CHANNEL_FILTER = "filtro"
        const val CHANNEL_ALERT = "alertas"
        const val NOTIF_FILTER = 2001
        const val NOTIF_ALERT = 2002
        private const val VPN_ADDRESS = "10.111.222.1"
        private const val FAKE_DNS = "10.111.222.2"

        @Volatile var running = false

        fun start(ctx: Context) {
            Prefs.setFlag(ctx, "filter_on", true)
            try {
                ctx.startForegroundService(Intent(ctx, FilterVpnService::class.java))
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo iniciar el filtro", e)
            }
        }

        fun stop(ctx: Context) {
            Prefs.setFlag(ctx, "filter_on", false)
            try {
                ctx.startService(Intent(ctx, FilterVpnService::class.java).setAction(ACTION_STOP))
            } catch (e: Exception) {
            }
        }

        fun ensureChannels(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannels(
                listOf(
                    NotificationChannel(CHANNEL_FILTER, "Filtro activo", NotificationManager.IMPORTANCE_LOW).apply {
                        setShowBadge(false)
                    },
                    NotificationChannel(CHANNEL_ALERT, "Alertas de Escudo", NotificationManager.IMPORTANCE_HIGH)
                )
            )
        }

        fun alert(ctx: Context, title: String, text: String) {
            ensureChannels(ctx)
            val open = PendingIntent.getActivity(ctx, 1, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            val n = Notification.Builder(ctx, CHANNEL_ALERT)
                .setSmallIcon(R.drawable.ic_shield)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            try {
                ctx.getSystemService(NotificationManager::class.java).notify(NOTIF_ALERT, n)
            } catch (e: SecurityException) {
            }
        }
    }

    private var tun: ParcelFileDescriptor? = null
    private var reader: Thread? = null
    private var pool: ExecutorService? = null
    private var out: FileOutputStream? = null
    private val fakeDnsBytes = InetAddress.getByName(FAKE_DNS).address

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            if (Commit.isActive(this)) {
                // Durante el compromiso el filtro no se puede apagar desde la app.
                Prefs.setFlag(this, "filter_on", true)
                return START_STICKY
            }
            shutdown()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        // Lo primero: pasar a primer plano (Android lo exige en pocos segundos).
        goForeground()
        if (tun == null) establish()
        return START_STICKY
    }

    private fun goForeground() {
        ensureChannels(this)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CHANNEL_FILTER)
            .setSmallIcon(R.drawable.ic_shield)
            .setContentTitle("🛡️ Escudo está protegiendo")
            .setContentText("Filtro de contenido para adultos activo")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_FILTER, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIF_FILTER, n)
            }
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo pasar a primer plano", e)
        }
    }

    private fun establish() {
        val builder = Builder()
            .setSession("Escudo")
            .addAddress(VPN_ADDRESS, 32)
            .addDnsServer(FAKE_DNS)
            .addRoute(FAKE_DNS, 32)
            .setMtu(1500)
            .setBlocking(true)
            .setConfigureIntent(
                PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            )
        // El "DNS seguro" de los navegadores va a estas IPs: se mandan al filtro y se descartan.
        for (ip in Lists.DOH_IPS) builder.addRoute(ip, 32)
        // Las consultas que Escudo hace al DNS familiar salen directo, sin pasar por su propio filtro.
        try {
            builder.addDisallowedApplication(packageName)
        } catch (e: PackageManager.NameNotFoundException) {
        }
        builder.setMetered(false)

        val fd = try {
            builder.establish()
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo crear el filtro", e)
            null
        }
        if (fd == null) {
            // Falta el permiso de VPN: se pide desde la app.
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        tun = fd
        out = FileOutputStream(fd.fileDescriptor)
        pool = Executors.newFixedThreadPool(8)
        running = true
        Prefs.get(this).edit()
            .putBoolean("vpn_running", true)
            .putBoolean("always_on", isAlwaysOn)
            .putBoolean("lockdown", isLockdownEnabled)
            .apply()

        reader = Thread({ readLoop(fd) }, "escudo-dns").apply { start() }
    }

    private fun readLoop(fd: ParcelFileDescriptor) {
        val input = FileInputStream(fd.fileDescriptor)
        val buf = ByteArray(32767)
        try {
            while (!Thread.currentThread().isInterrupted) {
                val n = input.read(buf)
                if (n <= 0) continue
                val packet = buf.copyOf(n)
                pool?.execute { handlePacket(packet) }
            }
        } catch (e: Exception) {
            Log.i(TAG, "Lectura del filtro terminada: ${e.message}")
        }
    }

    /** Recibe un paquete IP. Solo atiende consultas DNS (UDP puerto 53) hacia el DNS del filtro. */
    private fun handlePacket(p: ByteArray) {
        if (p.size < 28) return
        val version = (p[0].toInt() shr 4) and 0xF
        if (version != 4) return
        val ihl = (p[0].toInt() and 0xF) * 4
        if (p[9].toInt() != 17) return                         // solo UDP
        if (p.size < ihl + 8) return
        for (i in 0..3) if (p[16 + i] != fakeDnsBytes[i]) return   // otro destino (p. ej. DNS seguro): se descarta
        val dstPort = ((p[ihl + 2].toInt() and 0xFF) shl 8) or (p[ihl + 3].toInt() and 0xFF)
        if (dstPort != 53) return
        val srcIp = p.copyOfRange(12, 16)
        val srcPort = ((p[ihl].toInt() and 0xFF) shl 8) or (p[ihl + 1].toInt() and 0xFF)
        val dns = p.copyOfRange(ihl + 8, p.size)

        val name = Dns.questionName(dns) ?: return
        val reply = if (shouldBlock(name)) {
            Dns.blockedReply(dns)
        } else {
            forward(dns)
        } ?: return
        write(Dns.ipv4Udp(fakeDnsBytes, srcIp, 53, srcPort, reply))
    }

    private fun shouldBlock(name: String): Boolean {
        if (Lists.isDoh(name)) return true
        if (Lists.hasAdultWord(name)) return true
        if (Lists.isSocial(name) && Schedule.blockedNow(this)) return true
        return false
    }

    /** Pregunta al DNS familiar (y al de respaldo si el primero no responde). */
    private fun forward(query: ByteArray): ByteArray? {
        for (server in listOf(Lists.UPSTREAM_MAIN, Lists.UPSTREAM_BACKUP)) {
            try {
                DatagramSocket().use { s ->
                    protect(s)
                    s.soTimeout = 3000
                    s.send(DatagramPacket(query, query.size, InetAddress.getByName(server), 53))
                    val buf = ByteArray(4096)
                    val resp = DatagramPacket(buf, buf.size)
                    s.receive(resp)
                    return buf.copyOf(resp.length)
                }
            } catch (e: Exception) {
                Log.w(TAG, "DNS $server no respondió: ${e.message}")
            }
        }
        return null
    }

    private fun write(packet: ByteArray) {
        val o = out ?: return
        synchronized(o) {
            try {
                o.write(packet)
            } catch (e: Exception) {
            }
        }
    }

    override fun onRevoke() {
        // Otra VPN tomó el control o se apagó desde Ajustes.
        alert(this, "Escudo se desactivó", "Otra VPN tomó el control o se apagó el filtro. Abre Escudo para volver a activarlo.")
        shutdown()
        super.onRevoke()
    }

    private fun shutdown() {
        running = false
        Prefs.get(this).edit().putBoolean("vpn_running", false).apply()
        reader?.interrupt()
        reader = null
        pool?.shutdownNow()
        pool = null
        try {
            tun?.close()
        } catch (e: Exception) {
        }
        tun = null
        out = null
    }

    override fun onDestroy() {
        shutdown()
        super.onDestroy()
    }
}

/** Lectura y armado de mensajes DNS y paquetes IP, sin librerías. */
object Dns {
    /** Nombre consultado (en minúsculas), o null si el mensaje no es válido. */
    fun questionName(m: ByteArray): String? {
        if (m.size < 17) return null
        val qd = ((m[4].toInt() and 0xFF) shl 8) or (m[5].toInt() and 0xFF)
        if (qd < 1) return null
        val sb = StringBuilder()
        var i = 12
        while (i < m.size) {
            val len = m[i].toInt() and 0xFF
            if (len == 0) return sb.toString().lowercase()
            if (len and 0xC0 != 0) return null
            if (i + 1 + len > m.size) return null
            if (sb.isNotEmpty()) sb.append('.')
            for (k in 1..len) sb.append((m[i + k].toInt() and 0xFF).toChar())
            i += len + 1
        }
        return null
    }

    /** Respuesta "ese nombre no existe" (NXDOMAIN): la página no carga. */
    fun blockedReply(q: ByteArray): ByteArray? {
        var i = 12
        while (i < q.size && (q[i].toInt() and 0xFF) != 0) i += (q[i].toInt() and 0xFF) + 1
        val end = i + 1 + 4                     // fin del nombre + tipo + clase
        if (end > q.size) return null
        val r = q.copyOf(end)
        r[2] = (0x80 or (q[2].toInt() and 0x79)).toByte()   // es respuesta; conserva el código y "recursión deseada"
        r[3] = 0x83.toByte()                                  // recursión disponible + NXDOMAIN
        r[6] = 0; r[7] = 0                                    // sin respuestas
        r[8] = 0; r[9] = 0
        r[10] = 0; r[11] = 0
        r[4] = 0; r[5] = 1                                    // una pregunta
        return r
    }

    /** Envuelve la respuesta DNS en un paquete IPv4 + UDP de vuelta hacia la app que preguntó. */
    fun ipv4Udp(src: ByteArray, dst: ByteArray, srcPort: Int, dstPort: Int, payload: ByteArray): ByteArray {
        val total = 20 + 8 + payload.size
        val p = ByteArray(total)
        p[0] = 0x45
        p[2] = (total shr 8).toByte(); p[3] = total.toByte()
        p[8] = 64                                   // TTL
        p[9] = 17                                   // UDP
        System.arraycopy(src, 0, p, 12, 4)
        System.arraycopy(dst, 0, p, 16, 4)
        var sum = 0
        for (i in 0 until 20 step 2) sum += ((p[i].toInt() and 0xFF) shl 8) or (p[i + 1].toInt() and 0xFF)
        while (sum shr 16 != 0) sum = (sum and 0xFFFF) + (sum shr 16)
        val cs = sum.inv() and 0xFFFF
        p[10] = (cs shr 8).toByte(); p[11] = cs.toByte()
        val udpLen = 8 + payload.size
        p[20] = (srcPort shr 8).toByte(); p[21] = srcPort.toByte()
        p[22] = (dstPort shr 8).toByte(); p[23] = dstPort.toByte()
        p[24] = (udpLen shr 8).toByte(); p[25] = udpLen.toByte()
        // checksum UDP en 0 = "sin calcular" (permitido en IPv4)
        System.arraycopy(payload, 0, p, 28, payload.size)
        return p
    }
}
