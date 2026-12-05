package com.samuel.escudo

import android.app.admin.DeviceAdminReceiver
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService

/** Administrador del dispositivo: obliga a un paso extra antes de desinstalar Escudo. */
class AdminReceiver : DeviceAdminReceiver() {
    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        Commit.tick(context)
        return if (Commit.isActive(context)) {
            "Escudo: tu compromiso todavía no termina. Faltan ${Commit.format(Commit.remaining(context))}. " +
                "Tú decidiste esto para cuidarte. ¿De verdad quieres rendirte ahora?"
        } else {
            "Si desactivas esto, Escudo se podrá desinstalar."
        }
    }

    override fun onDisabled(context: Context, intent: Intent) {
        if (Commit.isActive(context)) {
            FilterVpnService.alert(
                context, "Se desactivó el administrador de Escudo",
                "Vuelve a abrir Escudo para activarlo otra vez."
            )
        }
    }
}

/** Al prender el celular, vuelve a encender el filtro si estaba activo. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Commit.tick(context)
        if (Prefs.flag(context, "filter_on") && VpnService.prepare(context) == null) {
            FilterVpnService.start(context)
        }
    }
}
