package com.kinetictech.sipca.view;

import com.kinetictech.sipca.model.Rol;
import com.kinetictech.sipca.model.Usuario;
import com.kinetictech.sipca.service.IncidenciaBroadcaster;
import com.kinetictech.sipca.service.ProduccionService;
import com.kinetictech.sipca.session.SesionHelper;
import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.DetachEvent;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.applayout.AppLayout;
import com.vaadin.flow.component.applayout.DrawerToggle;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.html.H1;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;

public class MainLayout extends AppLayout {

    // CU-18 FA-001: Administración y Vitrina ven y reciben las incidencias de Producción
    private final boolean recibeAlertas = SesionHelper.tieneAlgunRol(Rol.ADMIN, Rol.VENDEDOR_VITRINA);
    private Button btnIncidencias;
    private Runnable bajaAlertas;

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

        if (SesionHelper.tieneAlgunRol(Rol.ADMIN, Rol.PRODUCCION)) {
            menu.add(crearBotonMenu("Producción (MO_05)", VaadinIcon.CLIPBOARD_CHECK, "produccion"));
        }

        if (SesionHelper.tieneAlgunRol(Rol.ADMIN, Rol.CONTADOR)) {
            menu.add(crearBotonMenu("Historial de Ventas y Cortes", VaadinIcon.RECORDS, "reportes/historial"));
            menu.add(crearBotonMenu("Reporte Financiero", VaadinIcon.FILE_TABLE, "reportes/financiero"));
        }

        if (recibeAlertas) {
            btnIncidencias = new Button("Incidencias de Producción", VaadinIcon.WARNING.create(),
                    e -> abrirIncidencias());
            btnIncidencias.setWidthFull();
            btnIncidencias.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
            btnIncidencias.getStyle()
                    .set("justify-content", "flex-start")
                    .set("color", "#083d3b")
                    .set("font-weight", "500");
            menu.add(btnIncidencias);
            actualizarContadorIncidencias();
        }

        addToDrawer(menu);
    }

    @Override
    protected void onAttach(AttachEvent evento) {
        super.onAttach(evento);
        if (recibeAlertas) {
            UI ui = evento.getUI();
            bajaAlertas = IncidenciaBroadcaster.registrar(mensaje -> ui.access(() -> {
                actualizarContadorIncidencias();
                mostrarAlertaIncidencia(mensaje);
            }));
            actualizarContadorIncidencias();
        }
    }

    @Override
    protected void onDetach(DetachEvent evento) {
        if (bajaAlertas != null) {
            bajaAlertas.run();
            bajaAlertas = null;
        }
        super.onDetach(evento);
    }

    private ProduccionService servicioProduccion() {
        return UI.getCurrent().getSession().getService().getInstantiator().getOrCreate(ProduccionService.class);
    }

    private void actualizarContadorIncidencias() {
        if (btnIncidencias == null || UI.getCurrent() == null) {
            return;
        }
        long abiertas = servicioProduccion().contarIncidenciasAbiertas();
        btnIncidencias.setText(abiertas > 0
                ? "Incidencias de Producción (" + abiertas + ")" : "Incidencias de Producción");
        btnIncidencias.getStyle().set("color", abiertas > 0 ? "#b71c1c" : "#083d3b");
    }

    private void abrirIncidencias() {
        new IncidenciasDialog(servicioProduccion(), this::actualizarContadorIncidencias).open();
    }

    // Aviso inmediato cuando Producción reporta una incidencia (la sesión debe estar abierta)
    private void mostrarAlertaIncidencia(String mensaje) {
        Notification aviso = new Notification();
        aviso.addThemeVariants(NotificationVariant.LUMO_WARNING);
        aviso.setPosition(Notification.Position.TOP_END);
        aviso.setDuration(12000);
        Button ver = new Button("Ver", e -> {
            aviso.close();
            abrirIncidencias();
        });
        aviso.add(new HorizontalLayout(new Span(mensaje), ver));
        aviso.open();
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