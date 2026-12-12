package com.kinetictech.sipca.view;

import com.kinetictech.sipca.model.Producto;
import com.kinetictech.sipca.service.EntradaAlmacenService;
import com.kinetictech.sipca.service.EntradaAlmacenService.ComprobanteEntrada;
import com.kinetictech.sipca.service.EntradaAlmacenService.EntradaInvalidaException;
import com.kinetictech.sipca.service.EntradaAlmacenService.LineaComprobante;
import com.kinetictech.sipca.service.EntradaAlmacenService.LineaEntrada;
import com.kinetictech.sipca.session.SesionHelper;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.combobox.ComboBox;
import com.vaadin.flow.component.datepicker.DatePicker;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.grid.GridVariant;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.FlexComponent.Alignment;
import com.vaadin.flow.component.orderedlayout.FlexComponent.JustifyContentMode;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.BigDecimalField;
import com.vaadin.flow.component.textfield.TextField;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * CU-10: Registrar Entrada de Almacén.
 * Captura proveedor, folio de factura/remisión, fecha y partidas (producto, cantidad, costo);
 * valida cantidades > 0 (FA-002), confirma y muestra el comprobante con el folio único generado.
 * "Cancelar" descarta el formulario sin modificar existencias (FA-001).
 */
public class EntradaAlmacenDialog extends Dialog {

    private static final DateTimeFormatter FORMATO_FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final EntradaAlmacenService entradaService;
    private final Runnable onRegistrada;

    private final TextField txtProveedor = new TextField("Proveedor");
    private final TextField txtFolioDocumento = new TextField("Folio de factura / remisión");
    private final DatePicker dpFecha = new DatePicker("Fecha de recepción");

    private final ComboBox<Producto> cmbProducto = new ComboBox<>("Producto");
    private final BigDecimalField txtCantidad = new BigDecimalField("Cantidad recibida");
    private final BigDecimalField txtCosto = new BigDecimalField("Costo unitario");

    private final List<LineaVista> lineas = new ArrayList<>();
    private final Grid<LineaVista> tabla = new Grid<>();
    private final Span lblTotal = new Span();
    private final Span alertaError = new Span();

    /** Partida en captura (aún no confirmada). */
    private record LineaVista(Producto producto, BigDecimal cantidad, BigDecimal costo) {
        BigDecimal subtotal() {
            return cantidad.multiply(costo).setScale(2, RoundingMode.HALF_UP);
        }
    }

    public EntradaAlmacenDialog(EntradaAlmacenService entradaService, Runnable onRegistrada) {
        this.entradaService = entradaService;
        this.onRegistrada = onRegistrada;

        setHeaderTitle("Registrar Entrada de Almacén");
        setWidth("860px");
        setCloseOnOutsideClick(false);

        configurarCampos();
        configurarTabla();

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

        HorizontalLayout datosEntrada = new HorizontalLayout(txtProveedor, txtFolioDocumento, dpFecha);
        datosEntrada.setWidthFull();
        datosEntrada.expand(txtProveedor, txtFolioDocumento);

        H3 tituloPartidas = new H3("Productos recibidos");
        tituloPartidas.getStyle().set("margin", "8px 0 0 0").set("color", "#083d3b");

        Button btnAgregar = new Button("Agregar", VaadinIcon.PLUS.create(), e -> agregarLinea());
        btnAgregar.addThemeVariants(ButtonVariant.LUMO_CONTRAST);

        HorizontalLayout capturaLinea = new HorizontalLayout(cmbProducto, txtCantidad, txtCosto, btnAgregar);
        capturaLinea.setWidthFull();
        capturaLinea.setAlignItems(Alignment.END);
        capturaLinea.expand(cmbProducto);

        lblTotal.getStyle()
                .set("font-weight", "700")
                .set("font-size", "1.05rem")
                .set("color", "#083d3b");
        HorizontalLayout filaTotal = new HorizontalLayout(lblTotal);
        filaTotal.setWidthFull();
        filaTotal.setJustifyContentMode(JustifyContentMode.END);

        VerticalLayout contenido = new VerticalLayout(
                alertaError, datosEntrada, tituloPartidas, capturaLinea, tabla, filaTotal);
        contenido.setPadding(false);
        contenido.setSpacing(true);
        add(contenido);

        // FA-001: Cancelar antes de confirmar; no se modifican existencias
        Button btnCancelar = new Button("Cancelar", e -> close());
        Button btnConfirmar = new Button("Confirmar Entrada", VaadinIcon.CHECK.create(), e -> confirmar());
        btnConfirmar.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        btnConfirmar.getStyle().set("background-color", "#083d3b");
        getFooter().add(btnCancelar, btnConfirmar);

        actualizarResumen();
    }

    private void configurarCampos() {
        txtProveedor.setRequiredIndicatorVisible(true);
        txtProveedor.setMaxLength(120);

        txtFolioDocumento.setRequiredIndicatorVisible(true);
        txtFolioDocumento.setMaxLength(60);

        dpFecha.setRequiredIndicatorVisible(true);
        dpFecha.setLocale(Locale.of("es", "MX"));
        dpFecha.setValue(LocalDate.now());
        dpFecha.setMax(LocalDate.now());

        cmbProducto.setItems(entradaService.listarProductosRecibibles());
        cmbProducto.setItemLabelGenerator(p -> p.getCodigo() + " · " + p.getNombre());
        cmbProducto.setPlaceholder("Seleccione un producto del catálogo");
        cmbProducto.setRequiredIndicatorVisible(true);
        cmbProducto.setWidthFull();

        txtCantidad.setRequiredIndicatorVisible(true);
        txtCantidad.setWidth("160px");

        txtCosto.setRequiredIndicatorVisible(true);
        txtCosto.setPrefixComponent(new Span("$"));
        txtCosto.setWidth("160px");
    }

    private void configurarTabla() {
        tabla.addThemeVariants(GridVariant.LUMO_ROW_STRIPES, GridVariant.LUMO_COMPACT);
        tabla.setAllRowsVisible(true);
        tabla.setMinHeight("120px");

        tabla.addColumn(l -> l.producto().getCodigo()).setHeader("Código").setAutoWidth(true).setFlexGrow(0);
        tabla.addColumn(l -> l.producto().getNombre()).setHeader("Producto").setAutoWidth(true);
        tabla.addColumn(l -> l.cantidad().stripTrailingZeros().toPlainString())
                .setHeader("Cantidad").setAutoWidth(true).setFlexGrow(0);
        tabla.addColumn(l -> formatoMoneda(l.costo()))
                .setHeader("Costo unitario").setAutoWidth(true).setFlexGrow(0);
        tabla.addColumn(l -> formatoMoneda(l.subtotal()))
                .setHeader("Subtotal").setAutoWidth(true).setFlexGrow(0);
        tabla.addComponentColumn(linea -> {
            Button quitar = new Button(VaadinIcon.TRASH.create(), e -> {
                lineas.remove(linea);
                actualizarResumen();
            });
            quitar.addThemeVariants(ButtonVariant.LUMO_SMALL, ButtonVariant.LUMO_ERROR, ButtonVariant.LUMO_TERTIARY);
            quitar.setAriaLabel("Quitar partida");
            return quitar;
        }).setHeader("").setAutoWidth(true).setFlexGrow(0);
    }

    // CU-10 paso 3: agrega una partida validando cantidad y costo (FA-002)
    private void agregarLinea() {
        limpiarErrores();
        Producto producto = cmbProducto.getValue();
        BigDecimal cantidad = txtCantidad.getValue();
        BigDecimal costo = txtCosto.getValue();

        if (producto == null) {
            cmbProducto.setInvalid(true);
            cmbProducto.setErrorMessage("Seleccione un producto.");
            mostrarError("Seleccione el producto recibido.");
            return;
        }
        boolean cantidadInvalida = cantidad == null || cantidad.signum() <= 0;
        boolean costoInvalido = costo == null || costo.signum() <= 0;
        if (cantidadInvalida || costoInvalido) {
            if (cantidadInvalida) {
                txtCantidad.setInvalid(true);
                txtCantidad.setErrorMessage("Debe ser mayor a cero.");
            }
            if (costoInvalido) {
                txtCosto.setInvalid(true);
                txtCosto.setErrorMessage("Costo inválido.");
            }
            mostrarError(EntradaAlmacenService.MSG_CANTIDADES_INVALIDAS);
            return;
        }
        boolean yaAgregado = lineas.stream().anyMatch(l -> l.producto().getId().equals(producto.getId()));
        if (yaAgregado) {
            cmbProducto.setInvalid(true);
            cmbProducto.setErrorMessage("Ya fue agregado.");
            mostrarError("El producto ya fue agregado; quite la partida para modificarla.");
            return;
        }

        lineas.add(new LineaVista(producto,
                cantidad.setScale(3, RoundingMode.HALF_UP),
                costo.setScale(2, RoundingMode.HALF_UP)));
        cmbProducto.clear();
        txtCantidad.clear();
        txtCosto.clear();
        actualizarResumen();
    }

    private void actualizarResumen() {
        tabla.setItems(new ArrayList<>(lineas));
        BigDecimal total = lineas.stream().map(LineaVista::subtotal).reduce(BigDecimal.ZERO, BigDecimal::add);
        lblTotal.setText("Total de la entrada: " + formatoMoneda(total) + " · " + lineas.size() + " partida(s)");
    }

    // CU-10 pasos 5 y 6: confirmar, registrar y mostrar el comprobante
    private void confirmar() {
        limpiarErrores();
        List<LineaEntrada> partidas = lineas.stream()
                .map(l -> new LineaEntrada(l.producto().getId(), l.cantidad(), l.costo()))
                .toList();
        try {
            ComprobanteEntrada comprobante = entradaService.registrarEntrada(
                    txtProveedor.getValue(),
                    txtFolioDocumento.getValue(),
                    dpFecha.getValue(),
                    partidas,
                    SesionHelper.obtenerNombreUsuarioActual());
            onRegistrada.run();
            close();
            mostrarComprobante(comprobante);
        } catch (EntradaInvalidaException ex) {
            // FA-002: alerta y regreso a la captura; el formulario sigue abierto
            marcarCampo(ex.getMessage());
            mostrarError(ex.getMessage());
        } catch (IllegalArgumentException ex) {
            mostrarError(ex.getMessage());
        }
    }

    private void marcarCampo(String mensaje) {
        if (mensaje.contains("proveedor")) {
            txtProveedor.setInvalid(true);
            txtProveedor.setErrorMessage(mensaje);
        } else if (mensaje.contains("folio")) {
            txtFolioDocumento.setInvalid(true);
            txtFolioDocumento.setErrorMessage(mensaje);
        } else if (mensaje.contains("fecha")) {
            dpFecha.setInvalid(true);
            dpFecha.setErrorMessage(mensaje);
        }
    }

    private void mostrarComprobante(ComprobanteEntrada c) {
        Dialog dialogo = new Dialog();
        dialogo.setHeaderTitle("Entrada registrada · " + c.folio());
        dialogo.setWidth("720px");

        Span exito = new Span("La entrada se registró correctamente y las existencias fueron actualizadas.");
        exito.getStyle()
                .set("background-color", "#e8f5e9")
                .set("border", "1px solid #2e7d32")
                .set("color", "#1b5e20")
                .set("padding", "10px")
                .set("border-radius", "4px")
                .set("width", "100%")
                .set("box-sizing", "border-box");

        Span datos = new Span("Folio: " + c.folio()
                + " · Proveedor: " + c.proveedor()
                + " · Factura/Remisión: " + c.folioDocumento()
                + " · Recepción: " + c.fechaRecepcion().format(FORMATO_FECHA)
                + " · Registró: " + c.usuario());
        datos.getStyle().set("font-size", "0.9rem").set("color", "#455a64");

        Grid<LineaComprobante> detalle = new Grid<>();
        detalle.addThemeVariants(GridVariant.LUMO_ROW_STRIPES, GridVariant.LUMO_COMPACT);
        detalle.setAllRowsVisible(true);
        detalle.addColumn(LineaComprobante::codigo).setHeader("Código").setAutoWidth(true);
        detalle.addColumn(LineaComprobante::nombre).setHeader("Producto").setAutoWidth(true);
        detalle.addColumn(l -> l.cantidad().stripTrailingZeros().toPlainString()).setHeader("Cantidad");
        detalle.addColumn(l -> formatoMoneda(l.costoUnitario())).setHeader("Costo unit.");
        detalle.addColumn(l -> formatoMoneda(l.subtotal())).setHeader("Subtotal");
        detalle.addColumn(l -> l.existenciaResultante().stripTrailingZeros().toPlainString())
                .setHeader("Existencia actual");
        detalle.setItems(c.lineas());

        Span total = new Span("Total: " + formatoMoneda(c.total()));
        total.getStyle().set("font-weight", "700").set("color", "#083d3b");

        VerticalLayout contenido = new VerticalLayout(exito, datos, detalle, total);
        contenido.setPadding(false);
        dialogo.add(contenido);

        Button cerrar = new Button("Aceptar", e -> dialogo.close());
        cerrar.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        cerrar.getStyle().set("background-color", "#083d3b");
        dialogo.getFooter().add(cerrar);
        dialogo.open();

        Notification n = Notification.show(
                "Entrada " + c.folio() + " registrada.", 3500, Notification.Position.TOP_END);
        n.addThemeVariants(NotificationVariant.LUMO_SUCCESS);
    }

    private void limpiarErrores() {
        alertaError.setVisible(false);
        txtProveedor.setInvalid(false);
        txtFolioDocumento.setInvalid(false);
        dpFecha.setInvalid(false);
        cmbProducto.setInvalid(false);
        txtCantidad.setInvalid(false);
        txtCosto.setInvalid(false);
    }

    private void mostrarError(String mensaje) {
        alertaError.setText(mensaje);
        alertaError.setVisible(true);
    }

    private static String formatoMoneda(BigDecimal valor) {
        return String.format(Locale.US, "$ %,.2f", valor);
    }
}
