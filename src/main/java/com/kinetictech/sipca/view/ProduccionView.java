package com.kinetictech.sipca.view;

import com.kinetictech.sipca.model.EstadoOrden;
import com.kinetictech.sipca.model.Rol;
import com.kinetictech.sipca.service.ProduccionService;
import com.kinetictech.sipca.service.ProduccionService.DetalleTicket;
import com.kinetictech.sipca.service.ProduccionService.IncidenciaInvalidaException;
import com.kinetictech.sipca.service.ProduccionService.LineaSurtido;
import com.kinetictech.sipca.service.ProduccionService.TicketCola;
import com.kinetictech.sipca.service.ProduccionService.TicketNoDisponibleException;
import com.kinetictech.sipca.session.SesionHelper;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.grid.GridVariant;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.TextArea;
import com.vaadin.flow.data.value.ValueChangeMode;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.BeforeEnterObserver;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import java.util.List;

/**
 * MO_05 - Producción. CU-17: cola de Tickets de Preparación pendientes y su detalle de surtido.
 * CU-18: Marcar Pedido Listo / Reportar Incidencia.
 *
 * RNF-16: solo muestra cantidades y unidades; no hay precios ni montos. Desde la cola se marca un
 * pedido como listo en 2 clics (botón de la fila + confirmación).
 */
@Route(value = "produccion", layout = MainLayout.class)
@PageTitle("Producción | ERP SIPCA")
public class ProduccionView extends VerticalLayout implements BeforeEnterObserver {

    private final ProduccionService produccionService;

    private final Span avisoSinTickets = new Span(ProduccionService.MSG_SIN_TICKETS);
    private final Grid<TicketCola> tabla = new Grid<>();

    // Detalle del ticket seleccionado (CU-17 paso 4)
    private final VerticalLayout panelDetalle = new VerticalLayout();
    private final H3 tituloDetalle = new H3();
    private final Span datosDetalle = new Span();
    private final Span avisoIncidencia = new Span();
    private final Grid<LineaSurtido> tablaLineas = new Grid<>();

    private TicketCola seleccionado;
    private boolean actualizando;

    public ProduccionView(ProduccionService produccionService) {
        this.produccionService = produccionService;

        setSizeFull();
        setPadding(true);
        setSpacing(true);
        getStyle().set("overflow", "auto");

        H2 titulo = new H2("Tickets de preparación pendientes");
        titulo.getStyle().set("margin", "0").set("color", "#083d3b");

        // FA-001: el usuario refresca la cola cuando se registra un nuevo pago en Caja
        Button btnActualizar = new Button("Actualizar", VaadinIcon.REFRESH.create(), e -> actualizarCola());

        HorizontalLayout cabecera = new HorizontalLayout(titulo, btnActualizar);
        cabecera.setWidthFull();
        cabecera.setAlignItems(Alignment.CENTER);
        cabecera.expand(titulo);

        avisoSinTickets.setVisible(false);
        avisoSinTickets.getStyle()
                .set("background-color", "#fff8e1")
                .set("border", "1px solid #f9a825")
                .set("color", "#795548")
                .set("padding", "10px 14px")
                .set("border-radius", "6px");

        configurarTabla();
        configurarDetalle();
        add(cabecera, avisoSinTickets, tabla, panelDetalle);
    }

    @Override
    public void beforeEnter(BeforeEnterEvent event) {
        if (!SesionHelper.estaAutenticado()) {
            event.rerouteTo("inicio");
            return;
        }
        if (!SesionHelper.tieneAlgunRol(Rol.PRODUCCION, Rol.ADMIN)) {
            Notification alerta = Notification.show(
                    "Acceso denegado al módulo de Producción.", 4000, Notification.Position.TOP_END);
            alerta.addThemeVariants(NotificationVariant.LUMO_ERROR);
            event.rerouteTo(LoginView.class);
            return;
        }
        actualizarCola();
    }

    private void configurarTabla() {
        tabla.addThemeVariants(GridVariant.LUMO_ROW_STRIPES);
        tabla.setHeight("320px");
        tabla.setSelectionMode(Grid.SelectionMode.SINGLE);
        tabla.addColumn(TicketCola::folioVenta).setHeader("Folio de venta").setAutoWidth(true).setFlexGrow(0);
        tabla.addColumn(t -> t.fechaPago().format(Formato.FECHA)).setHeader("Fecha").setAutoWidth(true).setFlexGrow(0);
        tabla.addColumn(t -> t.fechaPago().format(Formato.HORA)).setHeader("Hora de pago").setAutoWidth(true).setFlexGrow(0);
        tabla.addColumn(t -> t.modalidad().getEtiqueta()).setHeader("Modalidad").setAutoWidth(true);
        tabla.addColumn(TicketCola::articulos).setHeader("Artículos").setAutoWidth(true).setFlexGrow(0);
        tabla.addComponentColumn(t -> etiquetaEstado(t.estado())).setHeader("Estado").setAutoWidth(true);
        // RNF-16: marcar listo en 2 clics (este botón + confirmación)
        tabla.addComponentColumn(t -> {
            Button listo = new Button("Marcar listo", VaadinIcon.CHECK.create(), e -> pedirConfirmacion(t.idOrden(), t.folioVenta()));
            listo.addThemeVariants(ButtonVariant.LUMO_SUCCESS, ButtonVariant.LUMO_SMALL);
            return listo;
        }).setHeader("").setAutoWidth(true).setFlexGrow(0);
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

        avisoIncidencia.setVisible(false);
        avisoIncidencia.getStyle()
                .set("background-color", "#ffebee")
                .set("border", "1px solid #c62828")
                .set("color", "#b71c1c")
                .set("padding", "8px 12px")
                .set("border-radius", "6px");

        // Solo lo necesario para surtir: sin precios ni montos (RNF-16)
        tablaLineas.addThemeVariants(GridVariant.LUMO_ROW_STRIPES);
        tablaLineas.setAllRowsVisible(true);
        tablaLineas.addColumn(LineaSurtido::codigo).setHeader("Código").setAutoWidth(true).setFlexGrow(0);
        tablaLineas.addColumn(LineaSurtido::producto).setHeader("Producto").setAutoWidth(true);
        tablaLineas.addColumn(l -> Formato.cantidad(l.cantidad())).setHeader("Cantidad a surtir").setAutoWidth(true).setFlexGrow(0);
        tablaLineas.addColumn(LineaSurtido::unidad).setHeader("Unidad de medida").setAutoWidth(true);

        Button btnListo = new Button("Marcar como Listo / Entregado", VaadinIcon.CHECK_CIRCLE.create(),
                e -> {
                    if (seleccionado != null) {
                        pedirConfirmacion(seleccionado.idOrden(), seleccionado.folioVenta());
                    }
                });
        btnListo.addThemeVariants(ButtonVariant.LUMO_PRIMARY, ButtonVariant.LUMO_SUCCESS);

        Button btnIncidencia = new Button("Reportar Incidencia", VaadinIcon.WARNING.create(),
                e -> {
                    if (seleccionado != null) {
                        abrirIncidencia(seleccionado.idOrden(), seleccionado.folioVenta());
                    }
                });
        btnIncidencia.addThemeVariants(ButtonVariant.LUMO_ERROR);

        HorizontalLayout acciones = new HorizontalLayout(btnListo, btnIncidencia);
        panelDetalle.add(tituloDetalle, datosDetalle, avisoIncidencia, tablaLineas, acciones);
    }

    // CU-17 pasos 1 y 2 (y FA-001 cuando no hay tickets)
    private void actualizarCola() {
        List<TicketCola> cola;
        try {
            cola = produccionService.listarCola(SesionHelper.obtenerNombreUsuarioActual());
        } catch (IllegalArgumentException ex) {
            avisarError(ex.getMessage());
            return;
        }
        actualizando = true;
        try {
            tabla.deselectAll();
            tabla.setItems(cola);
        } finally {
            actualizando = false;
        }
        seleccionado = null;
        panelDetalle.setVisible(false);
        avisoSinTickets.setVisible(cola.isEmpty());
        tabla.setVisible(!cola.isEmpty());
    }

    // CU-17 pasos 3 y 4
    private void seleccionar(TicketCola fila) {
        if (actualizando) {
            return;
        }
        seleccionado = fila;
        if (fila == null) {
            panelDetalle.setVisible(false);
            return;
        }
        try {
            mostrarDetalle(produccionService.consultarDetalle(fila.idOrden(), SesionHelper.obtenerNombreUsuarioActual()));
        } catch (TicketNoDisponibleException ex) {
            avisarNoDisponible(ex.getMessage());
        } catch (IllegalArgumentException ex) {
            avisarError(ex.getMessage());
        }
    }

    private void mostrarDetalle(DetalleTicket d) {
        tituloDetalle.setText("Pedido " + d.folioVenta());
        StringBuilder datos = new StringBuilder()
                .append("Pagado: ").append(d.fechaPago().format(Formato.FECHA_HORA))
                .append(" · Modalidad: ").append(d.modalidad().getEtiqueta());
        if (d.cliente() != null && !d.cliente().isBlank()) {
            datos.append(" · Cliente: ").append(d.cliente());
        }
        if (d.direccionEntrega() != null && !d.direccionEntrega().isBlank()) {
            datos.append(" · Entrega en: ").append(d.direccionEntrega());
        }
        datosDetalle.setText(datos.toString());
        boolean conIncidencia = d.estado() == EstadoOrden.CON_INCIDENCIA;
        avisoIncidencia.setVisible(conIncidencia);
        if (conIncidencia) {
            avisoIncidencia.setText("Con incidencia" + (d.motivoIncidencia() != null ? ": " + d.motivoIncidencia() : ""));
        }
        tablaLineas.setItems(d.lineas());
        panelDetalle.setVisible(true);
    }

    // CU-18 paso 3: confirmación de cierre del surtido
    private void pedirConfirmacion(Long idOrden, String folio) {
        Dialog dialogo = new Dialog();
        dialogo.setHeaderTitle("Confirmar surtido");
        dialogo.setCloseOnOutsideClick(false);
        dialogo.add(new Paragraph("¿Confirma que todos los artículos del pedido " + folio
                + " están completos y listos para su entrega? El ticket saldrá de la cola de pendientes."));
        Button btnConfirmar = new Button("Confirmar", VaadinIcon.CHECK.create(), e -> {
            dialogo.close();
            marcarListo(idOrden, folio);
        });
        btnConfirmar.addThemeVariants(ButtonVariant.LUMO_PRIMARY, ButtonVariant.LUMO_SUCCESS);
        Button btnCancelar = new Button("Cancelar", e -> dialogo.close());
        dialogo.getFooter().add(btnCancelar, btnConfirmar);
        dialogo.open();
    }

    // CU-18 pasos 4 y 5
    private void marcarListo(Long idOrden, String folio) {
        try {
            produccionService.marcarListo(idOrden, SesionHelper.obtenerNombreUsuarioActual());
            Notification ok = Notification.show("Pedido " + folio + " marcado como entregado.", 3500,
                    Notification.Position.TOP_END);
            ok.addThemeVariants(NotificationVariant.LUMO_SUCCESS);
        } catch (TicketNoDisponibleException ex) {
            avisarNoDisponible(ex.getMessage());
            return;
        } catch (IllegalArgumentException ex) {
            avisarError(ex.getMessage());
            return;
        }
        actualizarCola();
    }

    // CU-18 FA-001: campo para describir el motivo; el servicio alerta a Administración y Vitrina
    private void abrirIncidencia(Long idOrden, String folio) {
        Dialog dialogo = new Dialog();
        dialogo.setHeaderTitle("Reportar incidencia · " + folio);
        dialogo.setCloseOnOutsideClick(false);
        dialogo.setWidth("460px");

        TextArea txtMotivo = new TextArea("Motivo de la incidencia");
        txtMotivo.setPlaceholder("Faltante de mercancía, producto dañado, etc.");
        txtMotivo.setWidthFull();
        txtMotivo.setMinHeight("120px");
        txtMotivo.setMaxLength(500);
        txtMotivo.setValueChangeMode(ValueChangeMode.EAGER);
        txtMotivo.setHelperText("Obligatorio · máximo 500 caracteres");
        dialogo.add(txtMotivo);

        Button btnReportar = new Button("Reportar", VaadinIcon.WARNING.create());
        btnReportar.addThemeVariants(ButtonVariant.LUMO_PRIMARY, ButtonVariant.LUMO_ERROR);
        btnReportar.addClickListener(e -> {
            txtMotivo.setInvalid(false);
            try {
                produccionService.reportarIncidencia(idOrden, txtMotivo.getValue(), SesionHelper.obtenerNombreUsuarioActual());
            } catch (IncidenciaInvalidaException ex) {
                txtMotivo.setErrorMessage(ex.getMessage());
                txtMotivo.setInvalid(true);
                return;
            } catch (TicketNoDisponibleException ex) {
                dialogo.close();
                avisarNoDisponible(ex.getMessage());
                return;
            } catch (IllegalArgumentException ex) {
                dialogo.close();
                avisarError(ex.getMessage());
                return;
            }
            dialogo.close();
            Notification aviso = Notification.show(
                    "Incidencia registrada. Se avisó a Administración y Vitrina.", 4500, Notification.Position.TOP_END);
            aviso.addThemeVariants(NotificationVariant.LUMO_WARNING);
            actualizarCola();
        });
        Button btnCancelar = new Button("Cancelar", e -> dialogo.close());
        dialogo.getFooter().add(btnCancelar, btnReportar);
        dialogo.open();
    }

    private Span etiquetaEstado(EstadoOrden estado) {
        Span etiqueta = new Span(estado.getEtiqueta());
        boolean incidencia = estado == EstadoOrden.CON_INCIDENCIA;
        etiqueta.getStyle()
                .set("padding", "2px 10px")
                .set("border-radius", "12px")
                .set("font-size", "0.8rem")
                .set("font-weight", "600")
                .set("background-color", incidencia ? "#ffebee" : "#e3f2fd")
                .set("color", incidencia ? "#b71c1c" : "#0d47a1");
        return etiqueta;
    }

    // El ticket ya salió de la cola (otro operador lo entregó): se informa y se refresca
    private void avisarNoDisponible(String mensaje) {
        Notification aviso = Notification.show(mensaje, 5000, Notification.Position.TOP_END);
        aviso.addThemeVariants(NotificationVariant.LUMO_WARNING);
        actualizarCola();
    }

    private void avisarError(String mensaje) {
        Notification alerta = Notification.show(mensaje, 5000, Notification.Position.TOP_END);
        alerta.addThemeVariants(NotificationVariant.LUMO_ERROR);
    }
}
