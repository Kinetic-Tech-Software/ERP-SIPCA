package com.kinetictech.sipca.view;

import com.kinetictech.sipca.model.ModalidadPedido;
import com.kinetictech.sipca.service.PedidoService;
import com.kinetictech.sipca.service.PedidoService.LineaPedido;
import com.kinetictech.sipca.service.PedidoService.LineaPedidoDetalle;
import com.kinetictech.sipca.service.PedidoService.PedidoBloqueadoException;
import com.kinetictech.sipca.service.PedidoService.PedidoDetalle;
import com.kinetictech.sipca.service.PedidoService.PedidoInvalidoException;
import com.kinetictech.sipca.service.PedidoService.ProductoVendible;
import com.kinetictech.sipca.service.PedidoService.ResultadoPedido;
import com.kinetictech.sipca.service.PedidoService.StockInsuficienteException;
import com.kinetictech.sipca.session.SesionHelper;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.combobox.ComboBox;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.grid.GridVariant;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.FlexComponent.Alignment;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.BigDecimalField;
import com.vaadin.flow.component.textfield.TextField;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * CU-11 (Tomar Pedido) y CU-12 (Modificar Pedido).
 * Si {@code pedidoEditar} es null el formulario toma un pedido nuevo; si no, edita el pedido
 * pendiente de cobro conservando su folio.
 */
public class PedidoFormDialog extends Dialog {

    private final PedidoService pedidoService;
    private final PedidoDetalle pedidoEditar;
    private final Runnable onGuardado;

    private final ComboBox<ModalidadPedido> cmbModalidad = new ComboBox<>("Modalidad");
    private final TextField txtNombre = new TextField("Nombre del cliente");
    private final TextField txtTelefono = new TextField("Teléfono");
    private final TextField txtDireccion = new TextField("Dirección de entrega");

    private final ComboBox<ProductoVendible> cmbProducto = new ComboBox<>("Producto (código o nombre)");
    private final BigDecimalField txtCantidad = new BigDecimalField("Cantidad");

    private final List<LineaVista> lineas = new ArrayList<>();
    private final Grid<LineaVista> tabla = new Grid<>();
    private final Span lblResumen = new Span();
    private final Span alertaError = new Span();

    /** Partida en captura; conserva sus propios componentes para recalcular en vivo. */
    private static class LineaVista {
        final Long idProducto;
        final String codigo;
        final String nombre;
        final BigDecimal precio;
        final BigDecimal pesoUnitario;
        final BigDecimal disponible; // null cuando se desconoce (partida cargada en edición)
        BigDecimal cantidad;
        final BigDecimalField campoCantidad = new BigDecimalField();
        final Span lblSubtotal = new Span();

        LineaVista(Long idProducto, String codigo, String nombre, BigDecimal cantidad,
                   BigDecimal precio, BigDecimal pesoUnitario, BigDecimal disponible) {
            this.idProducto = idProducto;
            this.codigo = codigo;
            this.nombre = nombre;
            this.cantidad = cantidad;
            this.precio = precio;
            this.pesoUnitario = pesoUnitario;
            this.disponible = disponible;
        }

        BigDecimal subtotal() {
            return cantidad == null ? BigDecimal.ZERO
                    : cantidad.multiply(precio).setScale(2, RoundingMode.HALF_UP);
        }

        BigDecimal peso() {
            return cantidad == null ? BigDecimal.ZERO
                    : cantidad.multiply(pesoUnitario).setScale(3, RoundingMode.HALF_UP);
        }
    }

    public PedidoFormDialog(PedidoService pedidoService, PedidoDetalle pedidoEditar, Runnable onGuardado) {
        this.pedidoService = pedidoService;
        this.pedidoEditar = pedidoEditar;
        this.onGuardado = onGuardado;

        boolean esEdicion = pedidoEditar != null;
        setHeaderTitle(esEdicion ? "Modificar Pedido " + pedidoEditar.folio() : "Nuevo Pedido");
        setWidth("900px");
        setCloseOnOutsideClick(false);
        setCloseOnEsc(false);

        configurarCampos();
        configurarTabla();
        if (esEdicion) {
            cargarPedido();
        }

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

        HorizontalLayout filaCliente = new HorizontalLayout(cmbModalidad, txtNombre, txtTelefono);
        filaCliente.setWidthFull();
        filaCliente.expand(txtNombre);
        txtDireccion.setWidthFull();

        H3 tituloPartidas = new H3("Productos del pedido");
        tituloPartidas.getStyle().set("margin", "8px 0 0 0").set("color", "#083d3b");

        Button btnAgregar = new Button("Agregar", VaadinIcon.PLUS.create(), e -> agregarLinea());
        btnAgregar.addThemeVariants(ButtonVariant.LUMO_CONTRAST);
        HorizontalLayout capturaLinea = new HorizontalLayout(cmbProducto, txtCantidad, btnAgregar);
        capturaLinea.setWidthFull();
        capturaLinea.setAlignItems(Alignment.END);
        capturaLinea.expand(cmbProducto);

        lblResumen.getStyle().set("font-weight", "700").set("color", "#083d3b").set("font-size", "1.05rem");
        HorizontalLayout filaResumen = new HorizontalLayout(lblResumen);
        filaResumen.setWidthFull();
        filaResumen.setJustifyContentMode(com.vaadin.flow.component.orderedlayout.FlexComponent.JustifyContentMode.END);

        VerticalLayout contenido = new VerticalLayout(
                alertaError, filaCliente, txtDireccion, tituloPartidas, capturaLinea, tabla, filaResumen);
        contenido.setPadding(false);
        contenido.setSpacing(true);
        add(contenido);

        // CU-11 FA-002: Cancelar captura con confirmación
        Button btnCancelar = new Button("Cancelar", e -> confirmarCancelacion());
        Button btnGuardar = new Button(esEdicion ? "Guardar Cambios" : "Generar Orden",
                VaadinIcon.CHECK.create(), e -> guardar());
        btnGuardar.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        btnGuardar.getStyle().set("background-color", "#083d3b");
        getFooter().add(btnCancelar, btnGuardar);

        actualizarResumen();
    }

    private void configurarCampos() {
        cmbModalidad.setItems(ModalidadPedido.values());
        cmbModalidad.setItemLabelGenerator(ModalidadPedido::getEtiqueta);
        cmbModalidad.setValue(ModalidadPedido.MOSTRADOR);
        cmbModalidad.setAllowCustomValue(false);
        cmbModalidad.setRequiredIndicatorVisible(true);
        cmbModalidad.setWidth("260px");
        cmbModalidad.addValueChangeListener(e -> actualizarRequeridos());

        txtNombre.setMaxLength(120);
        txtTelefono.setMaxLength(20);
        txtTelefono.setWidth("180px");
        txtDireccion.setMaxLength(255);
        txtDireccion.setHelperText("Obligatorios nombre, teléfono y dirección si la modalidad es envío a domicilio.");

        // CU-11 paso 2: catálogo en tiempo real (activos con stock disponible)
        List<ProductoVendible> catalogo = pedidoService.listarProductosVendibles();
        cmbProducto.setItems(
                (item, filtro) -> {
                    String f = filtro == null ? "" : filtro.trim().toLowerCase(Locale.ROOT);
                    return item.codigo().toLowerCase(Locale.ROOT).contains(f)
                            || item.nombre().toLowerCase(Locale.ROOT).contains(f);
                },
                catalogo);
        cmbProducto.setItemLabelGenerator(p -> p.codigo() + " · " + p.nombre()
                + " (disp. " + p.existencia().stripTrailingZeros().toPlainString() + ")");
        cmbProducto.setPlaceholder("Busque por código o nombre");
        cmbProducto.setRequiredIndicatorVisible(true);

        txtCantidad.setRequiredIndicatorVisible(true);
        txtCantidad.setWidth("160px");

        actualizarRequeridos();
    }

    private void actualizarRequeridos() {
        boolean envio = cmbModalidad.getValue() == ModalidadPedido.ENVIO;
        txtNombre.setRequiredIndicatorVisible(envio);
        txtTelefono.setRequiredIndicatorVisible(envio);
        txtDireccion.setRequiredIndicatorVisible(envio);
    }

    private void configurarTabla() {
        tabla.addThemeVariants(GridVariant.LUMO_ROW_STRIPES, GridVariant.LUMO_COMPACT);
        tabla.setAllRowsVisible(true);
        tabla.setMinHeight("120px");

        tabla.addColumn(l -> l.codigo).setHeader("Código").setAutoWidth(true).setFlexGrow(0);
        tabla.addColumn(l -> l.nombre).setHeader("Producto").setAutoWidth(true);
        tabla.addColumn(l -> formatoMoneda(l.precio)).setHeader("Precio").setAutoWidth(true).setFlexGrow(0);
        tabla.addComponentColumn(l -> {
            BigDecimalField campo = l.campoCantidad;
            campo.setValue(l.cantidad);
            campo.setWidth("120px");
            campo.addValueChangeListener(e -> {
                campo.setInvalid(false);
                if (e.getValue() != null && e.getValue().signum() > 0) {
                    l.cantidad = e.getValue();
                } else {
                    campo.setInvalid(true);
                    campo.setErrorMessage("Mayor a cero");
                    l.cantidad = BigDecimal.ZERO;
                }
                l.lblSubtotal.setText(formatoMoneda(l.subtotal()));
                actualizarResumenTexto();
            });
            return campo;
        }).setHeader("Cantidad").setAutoWidth(true).setFlexGrow(0);
        tabla.addComponentColumn(l -> {
            l.lblSubtotal.setText(formatoMoneda(l.subtotal()));
            return l.lblSubtotal;
        }).setHeader("Subtotal").setAutoWidth(true).setFlexGrow(0);
        tabla.addComponentColumn(linea -> {
            Button quitar = new Button(VaadinIcon.TRASH.create(), e -> {
                lineas.remove(linea);
                actualizarResumen();
            });
            quitar.addThemeVariants(ButtonVariant.LUMO_SMALL, ButtonVariant.LUMO_ERROR, ButtonVariant.LUMO_TERTIARY);
            quitar.setAriaLabel("Quitar artículo");
            return quitar;
        }).setHeader("").setAutoWidth(true).setFlexGrow(0);
    }

    private void cargarPedido() {
        cmbModalidad.setValue(pedidoEditar.modalidad());
        txtNombre.setValue(pedidoEditar.clienteNombre() != null ? pedidoEditar.clienteNombre() : "");
        txtTelefono.setValue(pedidoEditar.clienteTelefono() != null ? pedidoEditar.clienteTelefono() : "");
        txtDireccion.setValue(pedidoEditar.clienteDireccion() != null ? pedidoEditar.clienteDireccion() : "");
        for (LineaPedidoDetalle d : pedidoEditar.lineas()) {
            lineas.add(new LineaVista(d.idProducto(), d.codigo(), d.nombre(), d.cantidad(),
                    d.precioUnitario(), d.pesoUnitarioKg(), null));
        }
    }

    // CU-11 paso 3: agrega el producto con su cantidad; avisa si supera la existencia (FA-001)
    private void agregarLinea() {
        limpiarErrores();
        ProductoVendible producto = cmbProducto.getValue();
        BigDecimal cantidad = txtCantidad.getValue();

        if (producto == null) {
            cmbProducto.setInvalid(true);
            cmbProducto.setErrorMessage("Seleccione un producto.");
            mostrarError("Seleccione el producto solicitado.");
            return;
        }
        if (cantidad == null || cantidad.signum() <= 0) {
            txtCantidad.setInvalid(true);
            txtCantidad.setErrorMessage("Debe ser mayor a cero.");
            mostrarError("La cantidad solicitada debe ser mayor a cero.");
            return;
        }
        if (lineas.stream().anyMatch(l -> l.idProducto.equals(producto.id()))) {
            cmbProducto.setInvalid(true);
            cmbProducto.setErrorMessage("Ya fue agregado.");
            mostrarError("El producto ya está en el pedido; modifique su cantidad en la tabla.");
            return;
        }
        if (cantidad.compareTo(producto.existencia()) > 0) {
            txtCantidad.setInvalid(true);
            txtCantidad.setErrorMessage("Máx. " + producto.existencia().stripTrailingZeros().toPlainString());
            mostrarError("Stock insuficiente para " + producto.codigo() + " · " + producto.nombre()
                    + ". Existencia física máxima disponible en almacén: "
                    + producto.existencia().stripTrailingZeros().toPlainString());
            return;
        }

        lineas.add(new LineaVista(producto.id(), producto.codigo(), producto.nombre(),
                cantidad.setScale(3, RoundingMode.HALF_UP), producto.precio(), producto.pesoKg(),
                producto.existencia()));
        cmbProducto.clear();
        txtCantidad.clear();
        actualizarResumen();
    }

    private void actualizarResumen() {
        tabla.setItems(new ArrayList<>(lineas));
        actualizarResumenTexto();
    }

    // CU-11 paso 4 / CU-12 paso 4: peso total e importe se recalculan automáticamente
    private void actualizarResumenTexto() {
        BigDecimal peso = lineas.stream().map(LineaVista::peso).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal total = lineas.stream().map(LineaVista::subtotal).reduce(BigDecimal.ZERO, BigDecimal::add);
        lblResumen.setText("Peso total: " + (peso.signum() == 0 ? "0" : peso.stripTrailingZeros().toPlainString())
                + " kg · Importe total: " + formatoMoneda(total));
    }

    private void guardar() {
        limpiarErrores();
        List<LineaPedido> partidas = lineas.stream()
                .map(l -> new LineaPedido(l.idProducto, l.cantidad))
                .toList();
        String usuario = SesionHelper.obtenerNombreUsuarioActual();
        try {
            ResultadoPedido r;
            if (pedidoEditar == null) {
                r = pedidoService.tomarPedido(cmbModalidad.getValue(), txtNombre.getValue(),
                        txtTelefono.getValue(), txtDireccion.getValue(), partidas, usuario);
            } else {
                r = pedidoService.modificarPedido(pedidoEditar.id(), cmbModalidad.getValue(),
                        txtNombre.getValue(), txtTelefono.getValue(), txtDireccion.getValue(), partidas, usuario);
            }
            String texto = (pedidoEditar == null ? "Pedido " : "Pedido actualizado ") + r.folio()
                    + " · " + r.estado().getEtiqueta()
                    + " · " + r.pesoTotalKg().stripTrailingZeros().toPlainString() + " kg"
                    + " · " + formatoMoneda(r.total());
            Notification n = Notification.show(texto, 6000, Notification.Position.TOP_END);
            n.addThemeVariants(NotificationVariant.LUMO_SUCCESS);
            onGuardado.run();
            close();
        } catch (StockInsuficienteException ex) {
            // FA-001 (CU-11) / FA-002 (CU-12): se indica el producto afectado y se regresa a la captura
            lineas.stream().filter(l -> l.idProducto.equals(ex.getIdProducto())).forEach(l -> {
                l.campoCantidad.setInvalid(true);
                l.campoCantidad.setErrorMessage("Máx. " + ex.getDisponible().stripTrailingZeros().toPlainString());
            });
            mostrarError(ex.getMessage() + ". Ajuste la cantidad o elimine el artículo.");
        } catch (PedidoBloqueadoException ex) {
            // CU-12 FA-001: Caja tomó el pedido mientras se editaba
            close();
            VentasView.mostrarAviso(ex.getMessage());
            onGuardado.run();
        } catch (PedidoInvalidoException ex) {
            marcarCampo(ex.getMessage());
            mostrarError(ex.getMessage());
        } catch (IllegalArgumentException ex) {
            mostrarError(ex.getMessage());
        }
    }

    private void marcarCampo(String mensaje) {
        if (mensaje.contains("envío")) {
            if (txtNombre.isEmpty()) {
                txtNombre.setInvalid(true);
                txtNombre.setErrorMessage("Obligatorio para envío.");
            }
            if (txtTelefono.isEmpty()) {
                txtTelefono.setInvalid(true);
                txtTelefono.setErrorMessage("Obligatorio para envío.");
            }
            if (txtDireccion.isEmpty()) {
                txtDireccion.setInvalid(true);
                txtDireccion.setErrorMessage("Obligatoria para envío.");
            }
        }
    }

    // CU-11 FA-002: confirmación; si acepta se descarta lo capturado sin afectar inventario
    private void confirmarCancelacion() {
        Dialog confirmar = new Dialog();
        confirmar.setHeaderTitle("Cancelar captura");
        confirmar.add(new Span("¿Desea cancelar la captura del pedido? Se descartarán los datos capturados."));
        Button no = new Button("No, continuar", e -> confirmar.close());
        Button si = new Button("Sí, cancelar", e -> {
            confirmar.close();
            close();
        });
        si.addThemeVariants(ButtonVariant.LUMO_PRIMARY, ButtonVariant.LUMO_ERROR);
        confirmar.getFooter().add(no, si);
        confirmar.open();
    }

    private void limpiarErrores() {
        alertaError.setVisible(false);
        cmbModalidad.setInvalid(false);
        txtNombre.setInvalid(false);
        txtTelefono.setInvalid(false);
        txtDireccion.setInvalid(false);
        cmbProducto.setInvalid(false);
        txtCantidad.setInvalid(false);
        lineas.forEach(l -> l.campoCantidad.setInvalid(false));
    }

    private void mostrarError(String mensaje) {
        alertaError.setText(mensaje);
        alertaError.setVisible(true);
    }

    private static String formatoMoneda(BigDecimal valor) {
        return String.format(Locale.US, "$ %,.2f", valor);
    }
}
