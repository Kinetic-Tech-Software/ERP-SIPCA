package com.kinetictech.sipca.view;

import com.kinetictech.sipca.model.EstadoOrden;
import com.kinetictech.sipca.model.Rol;
import com.kinetictech.sipca.service.HistorialService;
import com.kinetictech.sipca.service.HistorialService.CajeroOpcion;
import com.kinetictech.sipca.service.HistorialService.CorteHistorial;
import com.kinetictech.sipca.service.HistorialService.FiltroCortes;
import com.kinetictech.sipca.service.HistorialService.FiltroInvalidoException;
import com.kinetictech.sipca.service.HistorialService.FiltroVentas;
import com.kinetictech.sipca.service.HistorialService.Resultado;
import com.kinetictech.sipca.service.HistorialService.VentaHistorial;
import com.kinetictech.sipca.session.SesionHelper;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.combobox.ComboBox;
import com.vaadin.flow.component.datepicker.DatePicker;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.grid.GridVariant;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.FlexLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.tabs.TabSheet;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.BeforeEnterObserver;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;

/**
 * Módulo de Reportes. CU-19: Historial de Ventas y Cortes. Consulta de solo lectura con filtros
 * (rango de fechas, folio, cajero y estado) y detalle de cada registro. Solo Administrador y Contador.
 */
@Route(value = "reportes/historial", layout = MainLayout.class)
@PageTitle("Historial de Ventas y Cortes | ERP SIPCA")
public class HistorialView extends VerticalLayout implements BeforeEnterObserver {

    private static final Locale LOCALE_MX = Locale.of("es", "MX");

    private final HistorialService historialService;

    // ---- Ventas
    private final DatePicker ventasDesde = new DatePicker("Desde");
    private final DatePicker ventasHasta = new DatePicker("Hasta");
    private final TextField ventasFolio = new TextField("Folio de ticket o pedido");
    private final ComboBox<CajeroOpcion> ventasCajero = new ComboBox<>("Cajero");
    private final ComboBox<EstadoOrden> ventasEstado = new ComboBox<>("Estado de surtido");
    private final Grid<VentaHistorial> tablaVentas = new Grid<>();
    private final Span avisoVentas = new Span(HistorialService.MSG_SIN_RESULTADOS);
    private final Span resumenVentas = new Span();

    // ---- Cortes
    private final DatePicker cortesDesde = new DatePicker("Desde (cierre)");
    private final DatePicker cortesHasta = new DatePicker("Hasta (cierre)");
    private final TextField cortesFolio = new TextField("Folio (número de turno)");
    private final ComboBox<CajeroOpcion> cortesCajero = new ComboBox<>("Cajero");
    private final Grid<CorteHistorial> tablaCortes = new Grid<>();
    private final Span avisoCortes = new Span(HistorialService.MSG_SIN_RESULTADOS);
    private final Span resumenCortes = new Span();

    public HistorialView(HistorialService historialService) {
        this.historialService = historialService;

        setSizeFull();
        setPadding(true);
        setSpacing(true);
        getStyle().set("overflow", "auto");

        H2 titulo = new H2("Historial de Ventas y Cortes");
        titulo.getStyle().set("margin", "0").set("color", "#083d3b");
        Span leyenda = new Span("Consulta de solo lectura: los registros originales no se modifican.");
        leyenda.getStyle().set("color", "#5f6b73").set("font-size", "0.9rem");

        TabSheet pestanas = new TabSheet();
        pestanas.setWidthFull();
        pestanas.add("Ventas", crearPanelVentas());
        pestanas.add("Cortes de caja", crearPanelCortes());

        Button btnReporte = new Button("Generar Reporte Financiero", VaadinIcon.DOWNLOAD.create(),
                e -> com.vaadin.flow.component.UI.getCurrent().navigate(ReporteFinancieroView.class));
        btnReporte.addThemeVariants(ButtonVariant.LUMO_CONTRAST);

        add(titulo, leyenda, btnReporte, pestanas);
    }

    @Override
    public void beforeEnter(BeforeEnterEvent event) {
        if (!SesionHelper.estaAutenticado()) {
            event.rerouteTo("inicio");
            return;
        }
        if (!SesionHelper.tieneAlgunRol(Rol.ADMIN, Rol.CONTADOR)) {
            Notification alerta = Notification.show(
                    "Acceso denegado al módulo de Reportes.", 4000, Notification.Position.TOP_END);
            alerta.addThemeVariants(NotificationVariant.LUMO_ERROR);
            event.rerouteTo(LoginView.class);
            return;
        }
        cargarCajeros();
        buscarVentas();
        buscarCortes();
    }

    // ------------------------------------------------------------------
    // Pestaña de ventas
    // ------------------------------------------------------------------

    private VerticalLayout crearPanelVentas() {
        configurarFecha(ventasDesde);
        configurarFecha(ventasHasta);
        ventasFolio.setClearButtonVisible(true);
        ventasFolio.setMaxLength(20);
        configurarCajero(ventasCajero);
        ventasEstado.setItems(EstadoOrden.PENDIENTE, EstadoOrden.ENTREGADA, EstadoOrden.CON_INCIDENCIA);
        ventasEstado.setItemLabelGenerator(EstadoOrden::getEtiqueta);
        ventasEstado.setClearButtonVisible(true);
        ventasEstado.setPlaceholder("Todos");

        Button btnBuscar = botonBuscar(e -> buscarVentas());
        Button btnLimpiar = new Button("Limpiar filtros", VaadinIcon.ERASER.create(), e -> {
            ventasDesde.clear();
            ventasHasta.clear();
            ventasFolio.clear();
            ventasCajero.clear();
            ventasEstado.clear();
            buscarVentas();
        });

        FlexLayout filtros = new FlexLayout(ventasDesde, ventasHasta, ventasFolio, ventasCajero, ventasEstado, btnBuscar, btnLimpiar);
        estilizarFiltros(filtros);

        configurarAviso(avisoVentas);
        resumenVentas.getStyle().set("font-weight", "600").set("color", "#083d3b");

        tablaVentas.addThemeVariants(GridVariant.LUMO_ROW_STRIPES);
        tablaVentas.setHeight("420px");
        tablaVentas.addColumn(VentaHistorial::folioTicket).setHeader("Ticket").setAutoWidth(true).setFlexGrow(0);
        tablaVentas.addColumn(VentaHistorial::folioPedido).setHeader("Pedido").setAutoWidth(true).setFlexGrow(0);
        tablaVentas.addColumn(v -> v.fecha().format(Formato.FECHA_HORA)).setHeader("Fecha y hora").setAutoWidth(true).setFlexGrow(0);
        tablaVentas.addColumn(VentaHistorial::cajero).setHeader("Cajero").setAutoWidth(true);
        tablaVentas.addColumn(VentaHistorial::metodosPago).setHeader("Método de pago").setAutoWidth(true);
        tablaVentas.addColumn(v -> Formato.moneda(v.total())).setHeader("Monto total").setAutoWidth(true).setFlexGrow(0);
        tablaVentas.addColumn(VentaHistorial::estadoSurtido).setHeader("Surtido").setAutoWidth(true).setFlexGrow(0);
        tablaVentas.addComponentColumn(v -> {
            Button detalle = new Button("Ver detalle", VaadinIcon.EYE.create(), e -> verVenta(v));
            detalle.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);
            return detalle;
        }).setHeader("").setAutoWidth(true).setFlexGrow(0);
        tablaVentas.addItemDoubleClickListener(e -> verVenta(e.getItem()));

        VerticalLayout panel = new VerticalLayout(filtros, avisoVentas, tablaVentas, resumenVentas);
        panel.setPadding(false);
        return panel;
    }

    // Pasos 3 y 4 (y FA-001 cuando no hay coincidencias)
    private void buscarVentas() {
        FiltroVentas filtro = new FiltroVentas(
                ventasDesde.getValue(), ventasHasta.getValue(), ventasFolio.getValue(),
                ventasCajero.getValue() != null ? ventasCajero.getValue().id() : null, ventasEstado.getValue());
        Resultado<VentaHistorial> resultado;
        try {
            resultado = historialService.buscarVentas(filtro, SesionHelper.obtenerNombreUsuarioActual());
        } catch (FiltroInvalidoException ex) {
            avisarFiltro(ex.getMessage());
            return;
        } catch (IllegalArgumentException ex) {
            avisarError(ex.getMessage());
            return;
        }
        List<VentaHistorial> filas = resultado.filas();
        tablaVentas.setItems(filas);
        avisoVentas.setVisible(filas.isEmpty());
        tablaVentas.setVisible(!filas.isEmpty());
        BigDecimal total = filas.stream().map(VentaHistorial::total).reduce(BigDecimal.ZERO, BigDecimal::add);
        resumenVentas.setVisible(!filas.isEmpty());
        resumenVentas.setText(filas.size() + " ventas · Suma de montos: " + Formato.moneda(total)
                + (resultado.truncado()
                        ? " · Se muestran solo las " + HistorialService.MAX_FILAS + " más recientes; acote los filtros."
                        : ""));
    }

    // Pasos 5 y 6
    private void verVenta(VentaHistorial v) {
        try {
            new TicketDialog(historialService.consultarVenta(v.idTicket(), SesionHelper.obtenerNombreUsuarioActual()),
                    "Detalle de venta · " + v.folioTicket()).open();
        } catch (IllegalArgumentException ex) {
            avisarError(ex.getMessage());
        }
    }

    // ------------------------------------------------------------------
    // Pestaña de cortes
    // ------------------------------------------------------------------

    private VerticalLayout crearPanelCortes() {
        configurarFecha(cortesDesde);
        configurarFecha(cortesHasta);
        cortesFolio.setClearButtonVisible(true);
        cortesFolio.setMaxLength(12);
        configurarCajero(cortesCajero);

        Button btnBuscar = botonBuscar(e -> buscarCortes());
        Button btnLimpiar = new Button("Limpiar filtros", VaadinIcon.ERASER.create(), e -> {
            cortesDesde.clear();
            cortesHasta.clear();
            cortesFolio.clear();
            cortesCajero.clear();
            buscarCortes();
        });

        FlexLayout filtros = new FlexLayout(cortesDesde, cortesHasta, cortesFolio, cortesCajero, btnBuscar, btnLimpiar);
        estilizarFiltros(filtros);

        configurarAviso(avisoCortes);
        resumenCortes.getStyle().set("font-weight", "600").set("color", "#083d3b");

        tablaCortes.addThemeVariants(GridVariant.LUMO_ROW_STRIPES);
        tablaCortes.setHeight("420px");
        tablaCortes.addColumn(c -> "#" + c.idTurno()).setHeader("Turno").setAutoWidth(true).setFlexGrow(0);
        tablaCortes.addColumn(CorteHistorial::cajero).setHeader("Cajero").setAutoWidth(true);
        tablaCortes.addColumn(c -> c.apertura().format(Formato.FECHA_HORA)).setHeader("Apertura").setAutoWidth(true).setFlexGrow(0);
        tablaCortes.addColumn(c -> c.cierre().format(Formato.FECHA_HORA)).setHeader("Cierre").setAutoWidth(true).setFlexGrow(0);
        tablaCortes.addColumn(c -> Formato.moneda(c.totalVentas())).setHeader("Total de ventas").setAutoWidth(true).setFlexGrow(0);
        tablaCortes.addColumn(c -> Formato.moneda(c.efectivoEsperado())).setHeader("Efectivo esperado").setAutoWidth(true).setFlexGrow(0);
        tablaCortes.addColumn(c -> textoDiferencia(c.diferencia())).setHeader("Diferencia").setAutoWidth(true);
        tablaCortes.addComponentColumn(c -> {
            Button detalle = new Button("Ver detalle", VaadinIcon.EYE.create(), e -> verCorte(c));
            detalle.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);
            return detalle;
        }).setHeader("").setAutoWidth(true).setFlexGrow(0);
        tablaCortes.addItemDoubleClickListener(e -> verCorte(e.getItem()));

        VerticalLayout panel = new VerticalLayout(filtros, avisoCortes, tablaCortes, resumenCortes);
        panel.setPadding(false);
        return panel;
    }

    private void buscarCortes() {
        FiltroCortes filtro = new FiltroCortes(
                cortesDesde.getValue(), cortesHasta.getValue(), cortesFolio.getValue(),
                cortesCajero.getValue() != null ? cortesCajero.getValue().id() : null);
        Resultado<CorteHistorial> resultado;
        try {
            resultado = historialService.buscarCortes(filtro, SesionHelper.obtenerNombreUsuarioActual());
        } catch (FiltroInvalidoException ex) {
            avisarFiltro(ex.getMessage());
            return;
        } catch (IllegalArgumentException ex) {
            avisarError(ex.getMessage());
            return;
        }
        List<CorteHistorial> filas = resultado.filas();
        tablaCortes.setItems(filas);
        avisoCortes.setVisible(filas.isEmpty());
        tablaCortes.setVisible(!filas.isEmpty());
        BigDecimal total = filas.stream().map(CorteHistorial::totalVentas).reduce(BigDecimal.ZERO, BigDecimal::add);
        resumenCortes.setVisible(!filas.isEmpty());
        resumenCortes.setText(filas.size() + " cortes · Suma de ventas: " + Formato.moneda(total)
                + (resultado.truncado()
                        ? " · Se muestran solo los " + HistorialService.MAX_FILAS + " más recientes; acote los filtros."
                        : ""));
    }

    private void verCorte(CorteHistorial c) {
        try {
            new CorteDetalleDialog(historialService.consultarCorte(c.idTurno(), SesionHelper.obtenerNombreUsuarioActual())).open();
        } catch (IllegalArgumentException ex) {
            avisarError(ex.getMessage());
        }
    }

    private String textoDiferencia(BigDecimal d) {
        if (d == null) {
            return "Sin conteo";
        }
        if (d.signum() == 0) {
            return "Sin diferencia";
        }
        return (d.signum() > 0 ? "Sobrante " : "Faltante ") + Formato.moneda(d.abs());
    }

    // ------------------------------------------------------------------
    // Utilidades de pantalla
    // ------------------------------------------------------------------

    private void cargarCajeros() {
        try {
            List<CajeroOpcion> cajeros = historialService.listarCajeros(SesionHelper.obtenerNombreUsuarioActual());
            ventasCajero.setItems(cajeros);
            cortesCajero.setItems(cajeros);
        } catch (IllegalArgumentException ex) {
            avisarError(ex.getMessage());
        }
    }

    private void configurarFecha(DatePicker fecha) {
        fecha.setLocale(LOCALE_MX);
        fecha.setClearButtonVisible(true);
    }

    private void configurarCajero(ComboBox<CajeroOpcion> combo) {
        combo.setItemLabelGenerator(CajeroOpcion::nombre);
        combo.setClearButtonVisible(true);
        combo.setPlaceholder("Todos");
    }

    private Button botonBuscar(com.vaadin.flow.component.ComponentEventListener<com.vaadin.flow.component.ClickEvent<Button>> accion) {
        Button btn = new Button("Buscar", VaadinIcon.SEARCH.create(), accion);
        btn.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        btn.getStyle().set("background-color", "#083d3b");
        return btn;
    }

    private void estilizarFiltros(FlexLayout filtros) {
        filtros.setFlexWrap(FlexLayout.FlexWrap.WRAP);
        filtros.getStyle().set("gap", "12px").set("align-items", "flex-end");
    }

    private void configurarAviso(Span aviso) {
        aviso.setVisible(false);
        aviso.getStyle()
                .set("background-color", "#fff8e1")
                .set("border", "1px solid #f9a825")
                .set("color", "#795548")
                .set("padding", "10px 14px")
                .set("border-radius", "6px");
    }

    private void avisarFiltro(String mensaje) {
        Notification aviso = Notification.show(mensaje, 5000, Notification.Position.TOP_END);
        aviso.addThemeVariants(NotificationVariant.LUMO_WARNING);
    }

    private void avisarError(String mensaje) {
        Notification alerta = Notification.show(mensaje, 5000, Notification.Position.TOP_END);
        alerta.addThemeVariants(NotificationVariant.LUMO_ERROR);
    }
}
