package com.kinetictech.sipca.session;

import com.kinetictech.sipca.model.Rol;
import com.kinetictech.sipca.model.Usuario;
import com.vaadin.flow.server.VaadinSession;
import java.util.Arrays;

public final class SesionHelper {

    private SesionHelper() {
    }

    public static void iniciarSesion(Usuario usuario) {
        VaadinSession sesion = VaadinSession.getCurrent();
        if (sesion != null) {
            sesion.setAttribute(Usuario.class, usuario);
        }
    }

    public static Usuario obtenerUsuarioActual() {
        VaadinSession sesion = VaadinSession.getCurrent();
        return sesion != null ? sesion.getAttribute(Usuario.class) : null;
    }

    public static String obtenerNombreUsuarioActual() {
        Usuario actual = obtenerUsuarioActual();
        return actual != null ? actual.getNombreUsuario() : null;
    }

    public static boolean estaAutenticado() {
        return obtenerUsuarioActual() != null;
    }

    public static boolean esAdmin() {
        Usuario actual = obtenerUsuarioActual();
        return actual != null && actual.getRol() == Rol.ADMIN;
    }

    public static boolean tieneAlgunRol(Rol... rolesPermitidos) {
        Usuario actual = obtenerUsuarioActual();
        if (actual == null) {
            return false;
        }
        return Arrays.asList(rolesPermitidos).contains(actual.getRol());
    }

    public static void cerrarSesion() {
        VaadinSession sesion = VaadinSession.getCurrent();
        if (sesion != null) {
            sesion.setAttribute(Usuario.class, null);
            sesion.close();
        }
    }
}