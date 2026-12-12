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
            Button btnVentas = new Button("Ir a Ventas (MO_02)", VaadinIcon.CART.create(),
                    e -> UI.getCurrent().navigate("ventas"));
            btnVentas.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
            btnVentas.getStyle().set("background-color", "#083d3b");
            accesos.add(btnVentas);

            Button btnInventario = new Button("Ir a Inventario (MO_04)", VaadinIcon.PACKAGE.create(),
                    e -> UI.getCurrent().navigate("inventario"));
            btnInventario.addThemeVariants(ButtonVariant.LUMO_CONTRAST);
            accesos.add(btnInventario);
        }

        if (SesionHelper.tieneAlgunRol(Rol.CAJERO)) {
            Button btnCaja = new Button("Ir a Caja (MO_03)", VaadinIcon.CASH.create(),
                    e -> UI.getCurrent().navigate("caja"));
            btnCaja.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
            btnCaja.getStyle().set("background-color", "#083d3b");
            accesos.add(btnCaja);
        }

        if (SesionHelper.tieneAlgunRol(Rol.ADMIN, Rol.PRODUCCION)) {
            Button btnProduccion = new Button("Ir a Producción (MO_05)", VaadinIcon.CLIPBOARD_CHECK.create(),
                    e -> UI.getCurrent().navigate("produccion"));
            btnProduccion.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
            btnProduccion.getStyle().set("background-color", "#083d3b");
            accesos.add(btnProduccion);
        }
        if (SesionHelper.tieneAlgunRol(Rol.ADMIN, Rol.CONTADOR)) {
            Button btnHistorial = new Button("Historial de Ventas y Cortes", VaadinIcon.RECORDS.create(),
                    e -> UI.getCurrent().navigate("reportes/historial"));
            btnHistorial.addThemeVariants(ButtonVariant.LUMO_CONTRAST);
            accesos.add(btnHistorial);

            Button btnFinanciero = new Button("Reporte Financiero", VaadinIcon.FILE_TABLE.create(),
                    e -> UI.getCurrent().navigate("reportes/financiero"));
            btnFinanciero.addThemeVariants(ButtonVariant.LUMO_CONTRAST);
            accesos.add(btnFinanciero);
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
            case CAJERO -> "Desde Caja y Finanzas (MO_03) puedes abrir tu turno, cobrar los pedidos pendientes y hacer el corte de caja.";
            case PRODUCCION -> "Desde Producción (MO_05) consultas la cola de tickets de preparación, marcas los pedidos como listos y reportas incidencias de mercancía.";
            case VENDEDOR_VITRINA -> "Puedes tomar y modificar pedidos en Ventas (MO_02) y consultar el Catálogo de Inventario (MO_04).";
            case CONTADOR -> "Puedes consultar el Historial de Ventas y Cortes, exportar el Reporte Financiero, el Catálogo de Inventario (MO_04) y operar Ventas (MO_02) en suplencia operativa.";
            case ADMIN -> "Tienes acceso completo a Usuarios (MO_01), Ventas (MO_02), Inventario (MO_04), Producción (MO_05) y al Historial de Ventas y Cortes.";
        };
    }
}