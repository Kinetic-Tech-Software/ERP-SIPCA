package com.kinetictech.sipca.view;

import com.kinetictech.sipca.model.Producto;
import com.kinetictech.sipca.model.TipoProducto;
import com.kinetictech.sipca.service.ProductoService;
import com.kinetictech.sipca.service.ProductoService.ProductoInvalidoException;
import com.kinetictech.sipca.session.SesionHelper;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.combobox.ComboBox;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.BigDecimalField;
import com.vaadin.flow.component.textfield.TextArea;
import com.vaadin.flow.component.textfield.TextField;
import java.math.BigDecimal;

/**
 * CU-07 (Registrar Producto) y CU-08 (Editar Producto).
 * Si {@code productoEditar} es null el formulario trabaja en modo alta; si no, en modo edición.
 */
public class ProductoFormDialog extends Dialog {

    private final ProductoService productoService;
    private final Producto productoEditar;
    private final Runnable onGuardado;

    private final TextField txtCodigo = new TextField("Código");
    private final TextField txtNombre = new TextField("Nombre del producto");
    private final TextArea txtDescripcion = new TextArea("Descripción");
    private final ComboBox<TipoProducto> cmbTipo = new ComboBox<>("Categoría");
    private final TextField txtPresentacion = new TextField("Unidad de medida / presentación");
    private final BigDecimalField txtPeso = new BigDecimalField("Peso (kg)");
    private final BigDecimalField txtPrecio = new BigDecimalField("Precio de venta");
    private final BigDecimalField txtExistencia = new BigDecimalField("Existencia inicial");
    private final Span alertaError = new Span();

    public ProductoFormDialog(ProductoService productoService, Producto productoEditar, Runnable onGuardado) {
        this.productoService = productoService;
        this.productoEditar = productoEditar;
        this.onGuardado = onGuardado;

        boolean esEdicion = productoEditar != null;
        setHeaderTitle(esEdicion ? "Editar Producto" : "Registrar Producto");
        setWidth("520px");
        setCloseOnOutsideClick(false);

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

        configurarCampos(esEdicion);

        VerticalLayout formulario = new VerticalLayout(alertaError, txtCodigo, txtNombre, txtDescripcion);
        formulario.setPadding(false);
        formulario.setSpacing(true);

        HorizontalLayout filaCategoria = new HorizontalLayout(cmbTipo, txtPresentacion);
        filaCategoria.setWidthFull();
        filaCategoria.setSpacing(true);
        filaCategoria.expand(cmbTipo, txtPresentacion);
        formulario.add(filaCategoria);

        HorizontalLayout filaNumeros = new HorizontalLayout(txtPrecio, txtPeso);
        filaNumeros.setWidthFull();
        filaNumeros.setSpacing(true);
        filaNumeros.expand(txtPrecio, txtPeso);
        formulario.add(filaNumeros);

        if (esEdicion) {
            // RNF-15: el stock solo se incrementa mediante Registro de Entrada de Almacén (CU-10)
            Span infoStock = new Span("Existencia actual: "
                    + productoEditar.getStockActual().stripTrailingZeros().toPlainString()
                    + " · se modifica únicamente mediante Registrar Entrada de Almacén.");
            infoStock.getStyle().set("font-size", "0.85rem").set("color", "#455a64");
            formulario.add(infoStock);
        } else {
            formulario.add(txtExistencia);
        }
        add(formulario);

        // CU-07 FA-001 / CU-08 FA-001: Cancelar descarta los datos sin guardar
        Button btnCancelar = new Button("Cancelar", e -> close());
        Button btnGuardar = new Button(esEdicion ? "Guardar Cambios" : "Guardar Producto", e -> guardar(esEdicion));
        btnGuardar.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        btnGuardar.getStyle().set("background-color", "#083d3b");

        getFooter().add(btnCancelar, btnGuardar);
    }

    private void configurarCampos(boolean esEdicion) {
        txtCodigo.setRequiredIndicatorVisible(true);
        txtCodigo.setWidthFull();
        txtCodigo.setMaxLength(30);

        txtNombre.setRequiredIndicatorVisible(true);
        txtNombre.setWidthFull();
        txtNombre.setMaxLength(120);

        txtDescripcion.setWidthFull();
        txtDescripcion.setMaxLength(255);
        txtDescripcion.setMinHeight("80px");

        cmbTipo.setItems(TipoProducto.values());
        cmbTipo.setItemLabelGenerator(TipoProducto::getEtiqueta);
        cmbTipo.setRequiredIndicatorVisible(true);

        txtPresentacion.setRequiredIndicatorVisible(true);
        txtPresentacion.setMaxLength(60);
        txtPresentacion.setHelperText("Ej. Costal 40 kg, Frasco 500 ml, Pieza");

        txtPrecio.setRequiredIndicatorVisible(true);
        txtPrecio.setPrefixComponent(new Span("$"));

        txtPeso.setHelperText("Opcional");

        txtExistencia.setRequiredIndicatorVisible(true);
        txtExistencia.setValue(BigDecimal.ZERO);
        txtExistencia.setWidthFull();

        if (esEdicion) {
            // El código identifica al producto: se muestra pero no se modifica en CU-08
            txtCodigo.setValue(productoEditar.getCodigo());
            txtCodigo.setReadOnly(true);
            txtNombre.setValue(productoEditar.getNombre());
            txtDescripcion.setValue(productoEditar.getDescripcion() != null ? productoEditar.getDescripcion() : "");
            cmbTipo.setValue(productoEditar.getTipo());
            txtPresentacion.setValue(productoEditar.getPresentacion());
            txtPrecio.setValue(productoEditar.getPrecioVenta());
            txtPeso.setValue(productoEditar.getPesoKg());
        } else {
            txtCodigo.setHelperText("Debe ser único. Se guarda en mayúsculas.");
        }
    }

    private void guardar(boolean esEdicion) {
        limpiarErrores();
        try {
            String usuario = SesionHelper.obtenerNombreUsuarioActual();
            if (esEdicion) {
                boolean huboCambios = productoService.editarProducto(
                        productoEditar.getId(),
                        txtNombre.getValue(),
                        txtDescripcion.getValue(),
                        cmbTipo.getValue(),
                        txtPresentacion.getValue(),
                        txtPeso.getValue(),
                        txtPrecio.getValue(),
                        usuario);
                notificar(huboCambios
                                ? "Producto actualizado correctamente."
                                : "No se detectaron cambios en el producto.",
                        huboCambios ? NotificationVariant.LUMO_SUCCESS : NotificationVariant.LUMO_PRIMARY);
            } else {
                productoService.registrarProducto(
                        txtCodigo.getValue(),
                        txtNombre.getValue(),
                        txtDescripcion.getValue(),
                        cmbTipo.getValue(),
                        txtPresentacion.getValue(),
                        txtPeso.getValue(),
                        txtPrecio.getValue(),
                        txtExistencia.getValue(),
                        usuario);
                notificar("Producto registrado correctamente.", NotificationVariant.LUMO_SUCCESS);
            }
            onGuardado.run();
            close();
        } catch (ProductoInvalidoException ex) {
            // Señala el campo con error (CU-08 FA-002) y mantiene el formulario abierto
            marcarCampoInvalido(ex.getCampo(), ex.getMessage());
            mostrarError(ex.getMessage());
        } catch (IllegalArgumentException ex) {
            mostrarError(ex.getMessage());
        }
    }

    private void marcarCampoInvalido(String campo, String mensaje) {
        switch (campo) {
            case ProductoService.CAMPO_CODIGO -> {
                txtCodigo.setInvalid(true);
                txtCodigo.setErrorMessage(mensaje);
            }
            case ProductoService.CAMPO_NOMBRE -> {
                txtNombre.setInvalid(true);
                txtNombre.setErrorMessage(mensaje);
            }
            case ProductoService.CAMPO_DESCRIPCION -> {
                txtDescripcion.setInvalid(true);
                txtDescripcion.setErrorMessage(mensaje);
            }
            case ProductoService.CAMPO_TIPO -> {
                cmbTipo.setInvalid(true);
                cmbTipo.setErrorMessage(mensaje);
            }
            case ProductoService.CAMPO_PRESENTACION -> {
                txtPresentacion.setInvalid(true);
                txtPresentacion.setErrorMessage(mensaje);
            }
            case ProductoService.CAMPO_PESO -> {
                txtPeso.setInvalid(true);
                txtPeso.setErrorMessage(mensaje);
            }
            case ProductoService.CAMPO_PRECIO -> {
                txtPrecio.setInvalid(true);
                txtPrecio.setErrorMessage(mensaje);
            }
            case ProductoService.CAMPO_EXISTENCIA -> {
                txtExistencia.setInvalid(true);
                txtExistencia.setErrorMessage(mensaje);
            }
            default -> {
                // campo desconocido: el mensaje general ya se muestra en el aviso superior
            }
        }
    }

    private void limpiarErrores() {
        alertaError.setVisible(false);
        txtCodigo.setInvalid(false);
        txtNombre.setInvalid(false);
        txtDescripcion.setInvalid(false);
        cmbTipo.setInvalid(false);
        txtPresentacion.setInvalid(false);
        txtPeso.setInvalid(false);
        txtPrecio.setInvalid(false);
        txtExistencia.setInvalid(false);
    }

    private void mostrarError(String mensaje) {
        alertaError.setText(mensaje);
        alertaError.setVisible(true);
    }

    private void notificar(String mensaje, NotificationVariant variante) {
        Notification notificacion = Notification.show(mensaje, 3500, Notification.Position.TOP_END);
        notificacion.addThemeVariants(variante);
    }
}
