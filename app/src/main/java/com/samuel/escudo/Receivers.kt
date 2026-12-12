package com.samuel.escudo

import android.app.admin.DeviceAdminReceiver
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Administrador del dispositivo: obliga a un paso extra antes de desinstalar Escudo. */
class AdminReceiver : DeviceAdminReceiver() {
    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        Commit.tick(context)
        return if (Commit.isActive(context)) {
            "Escudo: tu reto todavía no termina. Faltan ${Commit.format(Commit.remaining(context))}. " +
                "Tú decidiste esto para cuidarte. ¿De verdad quieres rendirte ahora?"
        } else if (Commit.isLocked(context)) {
            "Escudo tiene candado. Abre Escudo y escribe tu contraseña antes de desactivarlo."
        } else {
            "Si desactivas esto, Escudo se podrá desinstalar."
        }
    }

    override fun onDisabled(context: Context, intent: Intent) {
        if (Commit.isProtected(context)) {
            Notify.alert(
                context, "Se desactivó el administrador de Escudo",
                "Vuelve a abrir Escudo para activarlo otra vez."
            )
        }
    }
}

/** Al prender el celular, actualiza el contador del compromiso. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Commit.tick(context)
    }
}
