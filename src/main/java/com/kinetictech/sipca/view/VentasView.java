package com.kinetictech.sipca.view;

import com.kinetictech.sipca.model.EstadoPedido;
import com.kinetictech.sipca.model.Rol;
import com.kinetictech.sipca.service.PedidoService;
import com.kinetictech.sipca.service.PedidoService.PedidoBloqueadoException;
import com.kinetictech.sipca.service.PedidoService.PedidoDetalle;
import com.kinetictech.sipca.service.PedidoService.PedidoResumen;
import com.kinetictech.sipca.session.SesionHelper;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.combobox.ComboBox;
import com.vaadin.flow.component.datepicker.DatePicker;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.grid.GridVariant;
import com.vaadin.flow.component.html.H2;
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
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * MO_02 - Gestión de Ventas: pedidos de Vitrina.
 * CU-11 Tomar Pedido ("Nuevo Pedido") y CU-12 Modificar Pedido (acción "Modificar" por fila).
 */
@Route(value = "ventas", layout = MainLayout.class)
@PageTitle("Ventas | ERP SIPCA")
public class VentasView extends VerticalLayout implements BeforeEnterObserver {

    private static final DateTimeFormatter FORMATO_HORA = DateTimeFormatter.ofPattern("HH:mm");

    private final PedidoService pedidoService;

    private final DatePicker filtroFecha = new DatePicker("Fecha");
    private final ComboBox<EstadoPedido> filtroEstado = new ComboBox<>("Estado");
    private final Grid<PedidoResumen> tabla = new Grid<>();
    private final Span avisoSinResultados = new Span("No hay pedidos para los criterios seleccionados");

    public VentasView(PedidoService pedidoService) {
        this.pedidoService = pedidoService;

        setSizeFull();
        setPadding(true);
        setSpacing(true);

        H2 titulo = new H2("Pedidos de Vitrina");
        titulo.getStyle().set("margin", "0").set("color", "#083d3b");

        // CU-11 paso 1: "Nuevo Pedido"
        Button btnNuevo = new Button("Nuevo Pedido", VaadinIcon.PLUS.create(), e -> abrirNuevoPedido());
        btnNuevo.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        btnNuevo.getStyle().set("background-color", "#083d3b");

        HorizontalLayout cabecera = new HorizontalLayout(titulo, btnNuevo);
        cabecera.setWidthFull();
        cabecera.setAlignItems(Alignment.CENTER);
        cabecera.expand(titulo);

        filtroFecha.setLocale(Locale.of("es", "MX"));
        filtroFecha.setValue(LocalDate.now());
        filtroFecha.addValueChangeListener(e -> actualizarTabla());

        filtroEstado.setItems(EstadoPedido.values());
        filtroEstado.setItemLabelGenerator(EstadoPedido::getEtiqueta);
        filtroEstado.setPlaceholder("Todos");
        filtroEstado.setClearButtonVisible(true);
        filtroEstado.addValueChangeListener(e -> actualizarTabla());

        Button btnActualizar = new Button("Actualizar", VaadinIcon.REFRESH.create(), e -> actualizarTabla());
        HorizontalLayout filtros = new HorizontalLayout(filtroFecha, filtroEstado, btnActualizar);
        filtros.setAlignItems(Alignment.END);

        avisoSinResultados.setVisible(false);
        avisoSinResultados.getStyle()
                .set("background-color", "#fff8e1")
                .set("border", "1px solid #f9a825")
                .set("color", "#795548")
                .set("padding", "10px 14px")
                .set("border-radius", "6px");

        configurarTabla();
        add(cabecera, filtros, avisoSinResultados, tabla);
        actualizarTabla();
    }

    @Override
    public void beforeEnter(BeforeEnterEvent event) {
        if (!SesionHelper.estaAutenticado()) {
            event.rerouteTo("inicio");
            return;
        }
        if (!SesionHelper.tieneAlgunRol(Rol.ADMIN, Rol.VENDEDOR_VITRINA, Rol.CONTADOR)) {
            Notification alerta = Notification.show(
                    "Acceso denegado al módulo de Ventas.", 4000, Notification.Position.TOP_END);
            alerta.addThemeVariants(NotificationVariant.LUMO_ERROR);
            event.rerouteTo(LoginView.class);
        }
    }

    private void configurarTabla() {
        tabla.addThemeVariants(GridVariant.LUMO_ROW_STRIPES);
        tabla.setSizeFull();

        tabla.addColumn(PedidoResumen::folio).setHeader("Folio").setAutoWidth(true).setFlexGrow(0);
        tabla.addColumn(p -> p.fecha().format(FORMATO_HORA)).setHeader("Hora").setAutoWidth(true).setFlexGrow(0);
        tabla.addColumn(p -> p.modalidad().getEtiqueta()).setHeader("Modalidad").setAutoWidth(true);
        tabla.addColumn(p -> p.cliente() != null ? p.cliente() : "Público en general")
                .setHeader("Cliente").setAutoWidth(true);
        tabla.addColumn(p -> p.pesoTotalKg().stripTrailingZeros().toPlainString() + " kg")
                .setHeader("Peso total").setAutoWidth(true).setFlexGrow(0);
        tabla.addColumn(p -> String.format(Locale.US, "$ %,.2f", p.total()))
                .setHeader("Importe").setAutoWidth(true).setFlexGrow(0);
        tabla.addComponentColumn(this::crearEtiquetaEstado).setHeader("Estado").setAutoWidth(true).setFlexGrow(0);
        tabla.addColumn(PedidoResumen::vendedor).setHeader("Atendió").setAutoWidth(true);

        // CU-12 paso 1: seleccionar el pedido pendiente que se desea modificar
        tabla.addComponentColumn(p -> {
            Button btnModificar = new Button("Modificar", VaadinIcon.EDIT.create(), e -> abrirModificar(p));
            btnModificar.addThemeVariants(ButtonVariant.LUMO_SMALL);
            btnModificar.setEnabled(p.estado() == EstadoPedido.PENDIENTE_COBRO);
            return btnModificar;
        }).setHeader("Acciones").setAutoWidth(true).setFlexGrow(0).setFrozenToEnd(true);
    }

    private Span crearEtiquetaEstado(PedidoResumen p) {
        String fondo;
        String color;
        switch (p.estado()) {
            case PENDIENTE_COBRO -> { fondo = "#fff3e0"; color = "#e65100"; }
            case EN_COBRO -> { fondo = "#e3f2fd"; color = "#1565c0"; }
            case PAGADO -> { fondo = "#e8f5e9"; color = "#2e7d32"; }
            default -> { fondo = "#ffebee"; color = "#c62828"; }
        }
        Span badge = new Span(p.estado().getEtiqueta());
        badge.getStyle()
                .set("padding", "4px 10px")
                .set("border-radius", "12px")
                .set("font-size", "0.8rem")
                .set("font-weight", "600")
                .set("background-color", fondo)
                .set("color", color);
        return badge;
    }

    private void actualizarTabla() {
        var pedidos = pedidoService.listarPedidos(filtroFecha.getValue(), filtroEstado.getValue());
        tabla.setItems(pedidos);
        avisoSinResultados.setVisible(pedidos.isEmpty());
    }

    private void abrirNuevoPedido() {
        new PedidoFormDialog(pedidoService, null, this::actualizarTabla).open();
    }

    // CU-12 pasos 2-3: verifica que Caja no lo haya tomado y abre el formulario editable
    private void abrirModificar(PedidoResumen resumen) {
        try {
            PedidoDetalle detalle = pedidoService.cargarPedidoParaEditar(resumen.id());
            new PedidoFormDialog(pedidoService, detalle, this::actualizarTabla).open();
        } catch (PedidoBloqueadoException ex) {
            mostrarAviso(ex.getMessage());
            actualizarTabla();
        } catch (IllegalArgumentException ex) {
            mostrarAviso(ex.getMessage());
            actualizarTabla();
        }
    }

    // CU-12 FA-001: aviso que el usuario cierra; si requiere más artículos genera una nueva orden (CU-11)
    static void mostrarAviso(String mensaje) {
        Dialog aviso = new Dialog();
        aviso.setHeaderTitle("Aviso");
        Span texto = new Span(mensaje);
        aviso.add(texto);
        Button cerrar = new Button("Cerrar", e -> aviso.close());
        cerrar.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        aviso.getFooter().add(cerrar);
        aviso.open();
    }
}
