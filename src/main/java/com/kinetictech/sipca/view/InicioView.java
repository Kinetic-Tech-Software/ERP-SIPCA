package com.kinetictech.sipca.view;

import com.kinetictech.sipca.model.Rol;
import com.kinetictech.sipca.model.Usuario;
import com.kinetictech.sipca.session.SesionHelper;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.BeforeEnterObserver;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;

@Route(value = "inicio", layout = MainLayout.class)
@PageTitle("Panel de Control | ERP SIPCA")
public class InicioView extends VerticalLayout implements BeforeEnterObserver {

    public InicioView() {
        setSizeFull();
        setPadding(true);
        setSpacing(true);

        Usuario actual = SesionHelper.obtenerUsuarioActual();
        if (actual == null) {
            return;
        }

        H2 saludo = new H2("Bienvenido, " + actual.getNombreCompleto());
        saludo.getStyle().set("margin", "0").set("color", "#083d3b");

        Paragraph rolInfo = new Paragraph("Rol activo: " + actual.getRol().getEtiqueta());
        rolInfo.getStyle().set("font-weight", "600").set("color", "#455a64").set("margin", "0");

        Paragraph descripcion = new Paragraph(obtenerMensajePorRol(actual.getRol()));
        descripcion.getStyle().set("color", "#5f6b73").set("max-width", "650px");

        HorizontalLayout accesos = new HorizontalLayout();
        if (SesionHelper.esAdmin()) {
            Button btnUsuarios = new Button("Ir a Usuarios (MO_01)", VaadinIcon.USERS.create(),
                    e -> UI.getCurrent().navigate("usuarios"));
            btnUsuarios.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
            btnUsuarios.getStyle().set("background-color", "#083d3b");
            accesos.add(btnUsuarios);
        }
        if (SesionHelper.tieneAlgunRol(Rol.ADMIN, Rol.VENDEDOR_VITRINA, Rol.CONTADOR)) {
            Button btnInventario = new Button("Ir a Inventario (MO_04)", VaadinIcon.PACKAGE.create(),
                    e -> UI.getCurrent().navigate("inventario"));
            btnInventario.addThemeVariants(ButtonVariant.LUMO_CONTRAST);
            accesos.add(btnInventario);
        }

        add(saludo, rolInfo, descripcion, accesos);
    }

    @Override
    public void beforeEnter(BeforeEnterEvent event) {
        if (!SesionHelper.estaAutenticado()) {
            event.rerouteTo(LoginView.class);
        }
    }

    private String obtenerMensajePorRol(Rol rol) {
        return switch (rol) {
            case CAJERO -> "Sesión iniciada correctamente. El módulo de Caja y Finanzas (MO_03) se integrará en el siguiente bloque del proyecto.";
            case PRODUCCION -> "Sesión iniciada correctamente. El módulo de Órdenes de Producción (MO_05) se integrará en el siguiente bloque del proyecto.";
            case VENDEDOR_VITRINA -> "Tienes acceso de consulta al Catálogo de Inventario (MO_04).";
            case CONTADOR -> "Tienes acceso de consulta al Catálogo de Inventario (MO_04).";
            case ADMIN -> "Tienes acceso completo a Gestión de Usuarios (MO_01) y Catálogo de Inventario (MO_04).";
        };
    }
}