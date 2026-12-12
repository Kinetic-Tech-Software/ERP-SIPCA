package com.kinetictech.sipca.service;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Alerta inmediata (CU-18 FA-001): avisa a las sesiones de Administración y Vitrina que están
 * abiertas cuando Producción reporta una incidencia. Las vistas se registran al conectarse
 * (MainLayout) y se dan de baja al salir. Funciona con {@code @Push} activo en AppShell.
 */
public final class IncidenciaBroadcaster {

    private static final List<Consumer<String>> ESCUCHAS = new CopyOnWriteArrayList<>();

    private IncidenciaBroadcaster() {
    }

    public static Runnable registrar(Consumer<String> escucha) {
        ESCUCHAS.add(escucha);
        return () -> ESCUCHAS.remove(escucha);
    }

    static void emitir(String mensaje) {
        for (Consumer<String> escucha : ESCUCHAS) {
            try {
                escucha.accept(mensaje);
            } catch (RuntimeException ignorada) {
                // una sesión cerrada no debe impedir avisar a las demás
            }
        }
    }
}
