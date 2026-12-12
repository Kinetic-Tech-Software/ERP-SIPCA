package com.kinetictech.sipca.view;

import com.kinetictech.sipca.model.EstadoPedido;
import com.kinetictech.sipca.model.Rol;
import com.kinetictech.sipca.service.CobroService;
import com.kinetictech.sipca.service.CobroService.LineaCobro;
import com.kinetictech.sipca.service.CobroService.PedidoNoDisponibleException;
import com.kinetictech.sipca.service.CobroService.PedidoParaCobro;
import com.kinetictech.sipca.service.CobroService.PedidoPendiente;
import com.kinetictech.sipca.service.CobroService.TurnoNoActivoException;
import com.kinetictech.sipca.service.TurnoCajaService;
import com.kinetictech.sipca.service.TurnoCajaService.TurnoInfo;
import com.kinetictech.sipca.session.SesionHelper;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.grid.GridVariant;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.BeforeEnterObserver;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import java.util.List;
import java.util.Optional;

/**
 * MO_03 - Caja. CU-14: Consultar Pedidos Pendientes. Solo accesible con un turno de caja abierto
 * (CU-13). Al seleccionar un pedido se verifica en tiempo real y se muestra su detalle; "Proceder
 * al Cobro" abre la pantalla de cobro (CU-15). Desde aquí también se llega al Corte de Caja (CU-16).
 */
@Route(value = "caja/cobros", layout = MainLayout.class)
@PageTitle("Pedidos por Cobrar | ERP SIPCA")
public class BandejaCobrosView extends VerticalLayout implements BeforeEnterObserver {

    private final CobroService cobroService;
    private final TurnoCajaService turnoService;

    private final Span infoTurno = new Span();
    private final Span avisoSinPedidos = new Span(CobroService.MSG_SIN_PENDIENTES);
    private final Grid<PedidoPendiente> tabla = new Grid<>();

    // Detalle del pedido seleccionado (CU-14 paso 4)
    private final VerticalLayout panelDetalle = new VerticalLayout();
    private final H3 tituloDetalle = new H3();
    private final Span datosDetalle = new Span();
    private final Grid<LineaCobro> tablaLineas = new Grid<>();
    private final Span totalDetalle = new Span();
    private final Button btnProceder = new Button("Proceder al Cobro", VaadinIcon.CASH.create());

    private PedidoPendiente seleccionado;
    private boolean actualizando;

    public BandejaCobrosView(CobroService cobroService, TurnoCajaService turnoService) {
        this.cobroService = cobroService;
        this.turnoService = turnoService;

        setSizeFull();
        setPadding(true);
        setSpacing(true);
        getStyle().set("overflow", "auto");

        H2 titulo = new H2("Pedidos pendientes por cobrar");
        titulo.getStyle().set("margin", "0").set("color", "#083d3b");

        Button btnActualizar = new Button("Actualizar", VaadinIcon.REFRESH.create(), e -> actualizarTabla());
        // CU-16 paso 1
        Button btnCorte = new Button("Corte de Caja / Cerrar Turno", VaadinIcon.CALC_BOOK.create(),
                e -> UI.getCurrent().navigate(CorteCajaView.class));
        btnCorte.addThemeVariants(ButtonVariant.LUMO_CONTRAST);

        HorizontalLayout cabecera = new HorizontalLayout(titulo, btnActualizar, btnCorte);
        cabecera.setWidthFull();
        cabecera.setAlignItems(Alignment.CENTER);
        cabecera.expand(titulo);

        infoTurno.getStyle()
                .set("background-color", "#e8f5e9")
                .set("border", "1px solid #2e7d32")
                .set("color", "#1b5e20")
                .set("padding", "8px 12px")
                .set("border-radius", "6px")
                .set("font-size", "0.9rem");

        avisoSinPedidos.setVisible(false);
        avisoSinPedidos.getStyle()
                .set("background-color", "#fff8e1")
                .set("border", "1px solid #f9a825")
                .set("color", "#795548")
                .set("padding", "10px 14px")
                .set("border-radius", "6px");

        configurarTabla();
        configurarDetalle();
        add(cabecera, infoTurno, avisoSinPedidos, tabla, panelDetalle);
    }

    @Override
    public void beforeEnter(BeforeEnterEvent event) {
        if (!SesionHelper.estaAutenticado()) {
            event.rerouteTo("inicio");
            return;
        }
        if (!SesionHelper.tieneAlgunRol(Rol.CAJERO)) {
            Notification alerta = Notification.show(
                    "Acceso denegado al módulo de Caja.", 4000, Notification.Position.TOP_END);
            alerta.addThemeVariants(NotificationVariant.LUMO_ERROR);
            event.rerouteTo(LoginView.class);
            return;
        }
        // La pantalla de cobros solo se habilita con un turno abierto
        Optional<TurnoInfo> turno = turnoService.buscarTurnoActivo(SesionHelper.obtenerNombreUsuarioActual());
        if (turno.isEmpty()) {
            event.forwardTo(CajaView.class);
            return;
        }
        TurnoInfo t = turno.get();
        infoTurno.setText("Turno #" + t.id() + " · Cajero: " + t.cajero()
                + " · Apertura: " + t.fechaApertura().format(Formato.FECHA_HORA)
                + " · Fondo inicial: " + Formato.moneda(t.fondoInicial()));
        actualizarTabla();
    }

    private void configurarTabla() {
        tabla.addThemeVariants(GridVariant.LUMO_ROW_STRIPES);
        tabla.setHeight("300px");
        tabla.setSelectionMode(Grid.SelectionMode.SINGLE);
        tabla.addColumn(PedidoPendiente::folio).setHeader("Folio").setAutoWidth(true).setFlexGrow(0);
        tabla.addColumn(p -> p.fecha().format(Formato.HORA)).setHeader("Hora").setAutoWidth(true).setFlexGrow(0);
        tabla.addColumn(PedidoPendiente::vendedor).setHeader("Vendedor").setAutoWidth(true);
        tabla.addColumn(p -> p.cliente() != null ? p.cliente() : "Público en general")
                .setHeader("Cliente").setAutoWidth(true);
        tabla.addColumn(p -> p.modalidad().getEtiqueta()).setHeader("Modalidad").setAutoWidth(true);
        tabla.addColumn(p -> Formato.cantidad(p.pesoTotalKg()) + " kg")
                .setHeader("Peso").setAutoWidth(true).setFlexGrow(0);
        tabla.addColumn(p -> Formato.moneda(p.total())).setHeader("Monto total").setAutoWidth(true).setFlexGrow(0);
        tabla.addColumn(p -> p.estado() == EstadoPedido.EN_COBRO ? "Abierto para cobro" : p.estado().getEtiqueta())
                .setHeader("Estado").setAutoWidth(true);
        tabla.asSingleSelect().addValueChangeListener(e -> seleccionar(e.getValue()));
    }

    private void configurarDetalle() {
        panelDetalle.setVisible(false);
        panelDetalle.setPadding(true);
        panelDetalle.setSpacing(true);
        panelDetalle.getStyle()
                .set("border", "1px solid #b0bec5")
                .set("border-radius", "6px")
                .set("background-color", "#fafcfc");

        tituloDetalle.getStyle().set("margin", "0").set("color", "#083d3b");
        datosDetalle.getStyle().set("color", "#5f6b73").set("font-size", "0.9rem");

        tablaLineas.addThemeVariants(GridVariant.LUMO_ROW_STRIPES, GridVariant.LUMO_COMPACT);
        tablaLineas.setAllRowsVisible(true);
        tablaLineas.addColumn(LineaCobro::codigo).setHeader("Código").setAutoWidth(true).setFlexGrow(0);
        tablaLineas.addColumn(LineaCobro::nombre).setHeader("Producto").setAutoWidth(true);
        tablaLineas.addColumn(l -> Formato.cantidad(l.cantidad())).setHeader("Cantidad").setAutoWidth(true).setFlexGrow(0);
        tablaLineas.addColumn(l -> Formato.moneda(l.precioUnitario())).setHeader("Precio unitario").setAutoWidth(true).setFlexGrow(0);
        tablaLineas.addColumn(l -> Formato.moneda(l.subtotal())).setHeader("Subtotal").setAutoWidth(true).setFlexGrow(0);

        totalDetalle.getStyle().set("font-size", "1.2rem").set("font-weight", "700").set("color", "#083d3b");

        // CU-14 paso 5
        btnProceder.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        btnProceder.getStyle().set("background-color", "#083d3b");
        btnProceder.addClickListener(e -> procederAlCobro());

        HorizontalLayout pie = new HorizontalLayout(totalDetalle, btnProceder);
        pie.setWidthFull();
        pie.setAlignItems(Alignment.CENTER);
        pie.expand(totalDetalle);

        panelDetalle.add(tituloDetalle, datosDetalle, tablaLineas, pie);
    }

    // CU-14 pasos 1 y 2 (y FA-001 cuando no hay pedidos)
    private void actualizarTabla() {
        List<PedidoPendiente> pendientes;
        try {
            pendientes = cobroService.listarPendientes(SesionHelper.obtenerNombreUsuarioActual());
        } catch (TurnoNoActivoException ex) {
            UI.getCurrent().navigate(CajaView.class);
            return;
        }
        actualizando = true;
        try {
            tabla.deselectAll();
            tabla.setItems(pendientes);
        } finally {
            actualizando = false;
        }
        seleccionado = null;
        panelDetalle.setVisible(false);
        avisoSinPedidos.setVisible(pendientes.isEmpty());
        tabla.setVisible(!pendientes.isEmpty());
    }

    // CU-14 pasos 3 y 4: verifica en tiempo real y despliega el detalle completo
    private void seleccionar(PedidoPendiente fila) {
        if (actualizando) {
            return;
        }
        seleccionado = fila;
        if (fila == null) {
            panelDetalle.setVisible(false);
            return;
        }
        try {
            PedidoParaCobro detalle = cobroService.consultarDetalle(
                    fila.id(), fila.fechaModificacion(), SesionHelper.obtenerNombreUsuarioActual());
            mostrarDetalle(detalle);
        } catch (PedidoNoDisponibleException ex) {
            avisarPedidoNoDisponible(ex.getMessage()); // FA-002
        } catch (TurnoNoActivoException ex) {
            UI.getCurrent().navigate(CajaView.class);
        }
    }

    private void mostrarDetalle(PedidoParaCobro p) {
        tituloDetalle.setText("Pedido " + p.folio());
        datosDetalle.setText("Cliente: " + (p.cliente() != null ? p.cliente() : "Público en general")
                + " · Modalidad: " + p.modalidad().getEtiqueta()
                + " · Peso total: " + Formato.cantidad(p.pesoTotalKg()) + " kg");
        tablaLineas.setItems(p.lineas());
        totalDetalle.setText("Total a cobrar: " + Formato.moneda(p.total()));
        panelDetalle.setVisible(true);
    }

    // CU-14 paso 5: deriva a CU-15
    private void procederAlCobro() {
        PedidoPendiente fila = seleccionado;
        if (fila == null) {
            return;
        }
        try {
            PedidoParaCobro pedido = cobroService.iniciarCobro(
                    fila.id(), fila.fechaModificacion(), SesionHelper.obtenerNombreUsuarioActual());
            new CobroDialog(cobroService, pedido, this::actualizarTabla).open();
        } catch (PedidoNoDisponibleException ex) {
            avisarPedidoNoDisponible(ex.getMessage()); // FA-002
        } catch (TurnoNoActivoException ex) {
            UI.getCurrent().navigate(CajaView.class);
        }
    }

    // FA-002: informa y refresca la lista para que el cajero vuelva a seleccionar
    private void avisarPedidoNoDisponible(String mensaje) {
        Notification aviso = Notification.show(mensaje, 5000, Notification.Position.TOP_END);
        aviso.addThemeVariants(NotificationVariant.LUMO_WARNING);
        actualizarTabla();
    }
}
