package com.kinetictech.sipca.view;

import com.kinetictech.sipca.model.Rol;
import com.kinetictech.sipca.model.Usuario;
import com.kinetictech.sipca.session.SesionHelper;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.applayout.AppLayout;
import com.vaadin.flow.component.applayout.DrawerToggle;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.html.H1;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;

public class MainLayout extends AppLayout {

    public MainLayout() {
        crearBarraSuperior();
        crearMenuLateral();
    }

    private void crearBarraSuperior() {
        DrawerToggle toggle = new DrawerToggle();
        toggle.getStyle().set("color", "#ffffff");

        H1 titulo = new H1("ERP SIPCA");
        titulo.getStyle()
                .set("font-size", "1.2rem")
                .set("margin", "0")
                .set("color", "#ffffff");

        Usuario actual = SesionHelper.obtenerUsuarioActual();
        String textoUsuario = actual != null
                ? actual.getNombreCompleto() + " (" + actual.getRol().getEtiqueta() + ")"
                : "";

        Span infoUsuario = new Span(textoUsuario);
        infoUsuario.getStyle()
                .set("color", "#e0f2f1")
                .set("font-size", "0.9rem");

        Button btnSalir = new Button("Cerrar sesión", VaadinIcon.SIGN_OUT.create(), e -> {
            SesionHelper.cerrarSesion();
            UI.getCurrent().getPage().setLocation("login");
        });
        btnSalir.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
        btnSalir.getStyle().set("color", "#ffffff");

        HorizontalLayout barra = new HorizontalLayout(toggle, titulo, infoUsuario, btnSalir);
        barra.setWidthFull();
        barra.setDefaultVerticalComponentAlignment(FlexComponent.Alignment.CENTER);
        barra.expand(titulo);
        barra.getStyle()
                .set("background-color", "#083d3b")
                .set("padding", "6px 16px");

        addToNavbar(barra);
    }

    private void crearMenuLateral() {
        VerticalLayout menu = new VerticalLayout();
        menu.setPadding(true);
        menu.setSpacing(true);
        menu.setSizeFull();
        menu.getStyle().set("background-color", "#eef3f5");

        Span encabezado = new Span("Módulos del Sistema");
        encabezado.getStyle()
                .set("font-weight", "600")
                .set("color", "#083d3b")
                .set("font-size", "0.85rem")
                .set("text-transform", "uppercase")
                .set("margin-bottom", "8px");

        menu.add(encabezado);
        menu.add(crearBotonMenu("Inicio", VaadinIcon.HOME, "inicio"));

        if (SesionHelper.esAdmin()) {
            Button btnUsuarios = crearBotonMenu("Usuarios (MO_01)", VaadinIcon.USERS, "usuarios");
            menu.add(btnUsuarios);
        }

        if (SesionHelper.tieneAlgunRol(Rol.ADMIN, Rol.VENDEDOR_VITRINA, Rol.CONTADOR)) {
            Button btnVentas = crearBotonMenu("Ventas (MO_02)", VaadinIcon.CART, "ventas");
            menu.add(btnVentas);

            Button btnInventario = crearBotonMenu("Inventario (MO_04)", VaadinIcon.PACKAGE, "inventario");
            menu.add(btnInventario);
        }

        if (SesionHelper.tieneAlgunRol(Rol.CAJERO)) {
            Button btnCaja = crearBotonMenu("Caja (MO_03)", VaadinIcon.CASH, "caja");
            menu.add(btnCaja);
        }

        addToDrawer(menu);
    }

    private Button crearBotonMenu(String texto, VaadinIcon icono, String ruta) {
        Button boton = new Button(texto, icono.create(), e -> UI.getCurrent().navigate(ruta));
        boton.setWidthFull();
        boton.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
        boton.getStyle()
                .set("justify-content", "flex-start")
                .set("color", "#083d3b")
                .set("font-weight", "500");
        return boton;
    }
}