package com.kinetictech.sipca.view;

import com.kinetictech.sipca.model.MetodoPago;
import com.kinetictech.sipca.service.CobroService;
import com.kinetictech.sipca.service.CobroService.CobroInvalidoException;
import com.kinetictech.sipca.service.CobroService.ExistenciaInsuficienteException;
import com.kinetictech.sipca.service.CobroService.LineaCobro;
import com.kinetictech.sipca.service.CobroService.PagoCaptura;
import com.kinetictech.sipca.service.CobroService.PedidoNoDisponibleException;
import com.kinetictech.sipca.service.CobroService.PedidoParaCobro;
import com.kinetictech.sipca.service.CobroService.TicketVenta;
import com.kinetictech.sipca.service.CobroService.TurnoNoActivoException;
import com.kinetictech.sipca.session.SesionHelper;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.grid.GridVariant;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.FlexComponent.JustifyContentMode;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.BigDecimalField;
import com.vaadin.flow.component.textfield.TextArea;
import com.vaadin.flow.data.value.ValueChangeMode;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.dao.DataAccessException;

/**
 * CU-15: Procesar Cobro. El cajero captura lo que entrega el cliente por método de pago
 * (efectivo, tarjeta y/o transferencia), el sistema calcula el cambio y, al confirmar, registra
 * el cobro, descuenta el inventario, genera la orden de Producción y muestra el ticket.
 * Si el cajero sale sin concretar, el pedido regresa a la bandeja de cobro.
 */
public class CobroDialog extends Dialog {

    private static final BigDecimal CERO = BigDecimal.ZERO;

    private final CobroService cobroService;
    private final PedidoParaCobro pedido;
    private final Runnable alFinalizar;
    private final String usuario;

    private final BigDecimalField txtEfectivo = new BigDecimalField("Efectivo recibido");
    private final BigDecimalField txtTarjeta = new BigDecimalField("Tarjeta");
    private final BigDecimalField txtTransferencia = new BigDecimalField("Transferencia");

    private final Span lblRecibido = new Span();
    private final Span lblCambio = new Span();
    private final Span lblFaltante = new Span();
    private final Span alertaError = new Span();

    private final Button btnConfirmar = new Button("Confirmar Cobro", VaadinIcon.CHECK.create());

    // true cuando el pedido ya se pagó o canceló: al cerrar no se libera
    private boolean finalizado;

    public CobroDialog(CobroService cobroService, PedidoParaCobro pedido, Runnable alFinalizar) {
        this.cobroService = cobroService;
        this.pedido = pedido;
        this.alFinalizar = alFinalizar;
        this.usuario = SesionHelper.obtenerNombreUsuarioActual();

        setHeaderTitle("Cobro del pedido " + pedido.folio());
        setWidth("680px");
        setCloseOnOutsideClick(false);

        VerticalLayout contenido = new VerticalLayout();
        contenido.setPadding(false);
        contenido.setSpacing(true);

        Span datos = new Span("Cliente: " + (pedido.cliente() != null ? pedido.cliente() : "Público en general")
                + " · Modalidad: " + pedido.modalidad().getEtiqueta());
        datos.getStyle().set("color", "#5f6b73").set("font-size", "0.9rem");

        contenido.add(datos, crearTablaLineas(), crearTotal(), crearAlerta(), crearPagos(), crearResumenPago());
        add(contenido);

        // Pie: Confirmar Cobro · Cancelar Pedido (FA-001) · Regresar
        btnConfirmar.addThemeVariants(ButtonVariant.LUMO_PRIMARY, ButtonVariant.LUMO_SUCCESS);
        btnConfirmar.setDisableOnClick(true);
        btnConfirmar.addClickListener(e -> confirmar());

        Button btnCancelarPedido = new Button("Cancelar Pedido", VaadinIcon.CLOSE_CIRCLE.create(),
                e -> abrirCancelacion());
        btnCancelarPedido.addThemeVariants(ButtonVariant.LUMO_ERROR, ButtonVariant.LUMO_TERTIARY);

        Button btnRegresar = new Button("Regresar", e -> close());
        getFooter().add(btnRegresar, btnCancelarPedido, btnConfirmar);

        // Esc, "Regresar" o cualquier cierre sin concretar libera el pedido
        addOpenedChangeListener(e -> {
            if (!e.isOpened() && !finalizado) {
                finalizado = true;
                cobroService.liberarCobro(pedido.id(), usuario);
                alFinalizar.run();
            }
        });

        recalcular();
    }

    private Grid<LineaCobro> crearTablaLineas() {
        Grid<LineaCobro> tabla = new Grid<>();
        tabla.addThemeVariants(GridVariant.LUMO_ROW_STRIPES, GridVariant.LUMO_COMPACT);
        tabla.setAllRowsVisible(true);
        tabla.addColumn(LineaCobro::nombre).setHeader("Producto").setAutoWidth(true);
        tabla.addColumn(l -> Formato.cantidad(l.cantidad())).setHeader("Cant.").setAutoWidth(true).setFlexGrow(0);
        tabla.addColumn(l -> Formato.moneda(l.precioUnitario())).setHeader("Precio").setAutoWidth(true).setFlexGrow(0);
        tabla.addColumn(l -> Formato.moneda(l.subtotal())).setHeader("Subtotal").setAutoWidth(true).setFlexGrow(0);
        tabla.setItems(pedido.lineas());
        return tabla;
    }

    private Span crearTotal() {
        Span total = new Span("Total a pagar: " + Formato.moneda(pedido.total()));
        total.getStyle().set("font-size", "1.4rem").set("font-weight", "700").set("color", "#083d3b");
        return total;
    }

    private Span crearAlerta() {
        alertaError.setVisible(false);
        alertaError.getStyle()
                .set("background-color", "#fdecec")
                .set("border", "1px solid #d32f2f")
                .set("color", "#b71c1c")
                .set("padding", "10px")
                .set("border-radius", "4px")
                .set("font-size", "0.88rem")
                .set("width", "100%")
                .set("box-sizing", "border-box");
        return alertaError;
    }

    private HorizontalLayout crearPagos() {
        for (BigDecimalField campo : List.of(txtEfectivo, txtTarjeta, txtTransferencia)) {
            campo.setPrefixComponent(new Span("$"));
            campo.setValueChangeMode(ValueChangeMode.EAGER);
            campo.setWidth("190px");
            campo.addValueChangeListener(e -> recalcular());
        }
        txtEfectivo.setHelperText("Admite cambio");
        HorizontalLayout fila = new HorizontalLayout(txtEfectivo, txtTarjeta, txtTransferencia);
        fila.setWidthFull();
        return fila;
    }

    private HorizontalLayout crearResumenPago() {
        for (Span s : List.of(lblRecibido, lblCambio, lblFaltante)) {
            s.getStyle().set("font-weight", "600");
        }
        HorizontalLayout fila = new HorizontalLayout(lblRecibido, lblFaltante, lblCambio);
        fila.setWidthFull();
        fila.setJustifyContentMode(JustifyContentMode.BETWEEN);
        return fila;
    }

    private static BigDecimal valor(BigDecimalField campo) {
        return campo.getValue() == null ? CERO : campo.getValue();
    }

    // CU-15 paso 2: suma lo recibido, calcula el cambio y bloquea el botón si no alcanza (FA-002)
    private void recalcular() {
        BigDecimal efectivo = valor(txtEfectivo);
        BigDecimal tarjeta = valor(txtTarjeta);
        BigDecimal transferencia = valor(txtTransferencia);
        BigDecimal total = pedido.total();
        BigDecimal recibido = efectivo.add(tarjeta).add(transferencia);
        BigDecimal noEfectivo = tarjeta.add(transferencia);

        lblRecibido.setText("Recibido: " + Formato.moneda(recibido));

        String error = null;
        if (efectivo.signum() < 0 || tarjeta.signum() < 0 || transferencia.signum() < 0) {
            error = "Los montos recibidos no pueden ser negativos.";
        } else if (recibido.compareTo(total) < 0) {
            if (recibido.signum() > 0) {
                error = CobroService.MSG_MONTO_INSUFICIENTE;
            }
        } else if (noEfectivo.compareTo(total) > 0) {
            error = "Los pagos con tarjeta o transferencia no pueden exceder el total a pagar.";
        } else if (efectivo.signum() > 0 && noEfectivo.compareTo(total) >= 0) {
            error = "El pago con tarjeta o transferencia ya cubre el total; no capture efectivo.";
        }

        boolean cubre = error == null && recibido.compareTo(total) >= 0;
        lblFaltante.setText("Faltante: " + Formato.moneda(cubre ? CERO : total.subtract(recibido).max(CERO)));
        lblCambio.setText("Cambio: " + Formato.moneda(cubre ? recibido.subtract(total) : CERO));
        lblCambio.getStyle().set("color", cubre ? "#1b5e20" : "inherit");

        alertaError.setText(error != null ? error : "");
        alertaError.setVisible(error != null);
        btnConfirmar.setEnabled(cubre);
    }

    // CU-15 pasos 3 a 6
    private void confirmar() {
        List<PagoCaptura> pagos = List.of(
                new PagoCaptura(MetodoPago.EFECTIVO, valor(txtEfectivo)),
                new PagoCaptura(MetodoPago.TARJETA, valor(txtTarjeta)),
                new PagoCaptura(MetodoPago.TRANSFERENCIA, valor(txtTransferencia)));
        try {
            TicketVenta ticket = cobroService.cobrar(pedido.id(), pagos, usuario);
            finalizado = true;
            close();
            alFinalizar.run();
            new TicketDialog(ticket).open();
        } catch (CobroInvalidoException ex) {
            mostrarError(ex.getMessage()); // incluye FA-002 (monto insuficiente)
        } catch (ExistenciaInsuficienteException ex) {
            mostrarError(ex.getMessage());
        } catch (PedidoNoDisponibleException ex) {
            terminarSinCobro(ex.getMessage(), NotificationVariant.LUMO_WARNING);
        } catch (TurnoNoActivoException ex) {
            finalizado = true;
            close();
            UI.getCurrent().navigate(CajaView.class);
        } catch (DataAccessException ex) {
            mostrarError("No se pudo registrar el cobro. No se realizó ningún cambio; intente de nuevo.");
        } catch (IllegalArgumentException ex) {
            mostrarError(ex.getMessage());
        }
    }

    private void mostrarError(String mensaje) {
        recalcular(); // el clic desactivó el botón (setDisableOnClick); vuelve a quedar disponible
        alertaError.setText(mensaje);
        alertaError.setVisible(true);
    }

    private void terminarSinCobro(String mensaje, NotificationVariant variante) {
        finalizado = true;
        close();
        Notification aviso = Notification.show(mensaje, 5000, Notification.Position.TOP_END);
        aviso.addThemeVariants(variante);
        alFinalizar.run();
    }

    // FA-001: cancelación del pedido con motivo obligatorio
    private void abrirCancelacion() {
        Dialog dialogo = new Dialog();
        dialogo.setHeaderTitle("Cancelar pedido " + pedido.folio());
        dialogo.setWidth("460px");
        dialogo.setCloseOnOutsideClick(false);

        TextArea txtMotivo = new TextArea("Motivo de cancelación");
        txtMotivo.setRequiredIndicatorVisible(true);
        txtMotivo.setMaxLength(255);
        txtMotivo.setWidthFull();
        txtMotivo.setHelperText("Obligatorio. El inventario no se modifica.");

        Button btnConfirmarCancelacion = new Button("Cancelar pedido", VaadinIcon.CLOSE_CIRCLE.create());
        btnConfirmarCancelacion.addThemeVariants(ButtonVariant.LUMO_PRIMARY, ButtonVariant.LUMO_ERROR);
        btnConfirmarCancelacion.addClickListener(e -> {
            try {
                cobroService.cancelarPedido(pedido.id(), txtMotivo.getValue(), usuario);
                dialogo.close();
                terminarSinCobro("Pedido " + pedido.folio() + " cancelado. El inventario no cambió.",
                        NotificationVariant.LUMO_SUCCESS);
            } catch (CobroInvalidoException ex) {
                txtMotivo.setInvalid(true);
                txtMotivo.setErrorMessage(ex.getMessage());
            } catch (PedidoNoDisponibleException ex) {
                dialogo.close();
                terminarSinCobro(ex.getMessage(), NotificationVariant.LUMO_WARNING);
            } catch (TurnoNoActivoException ex) {
                dialogo.close();
                finalizado = true;
                close();
                UI.getCurrent().navigate(CajaView.class);
            }
        });
        Button btnVolver = new Button("Volver al cobro", e -> dialogo.close());

        dialogo.add(txtMotivo);
        dialogo.getFooter().add(btnVolver, btnConfirmarCancelacion);
        dialogo.open();
    }
}
