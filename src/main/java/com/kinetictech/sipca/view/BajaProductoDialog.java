package com.kinetictech.sipca.view;

import com.kinetictech.sipca.model.Producto;
import com.kinetictech.sipca.service.ProductoService;
import com.kinetictech.sipca.session.SesionHelper;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.TextArea;

/**
 * CU-09: Eliminar Producto (baja lógica).
 * Muestra el cuadro de confirmación (paso 2). "Sí, desactivar" ejecuta la baja lógica (paso 4);
 * "No / Cancelar" aborta sin cambios (FA-001).
 */
public class BajaProductoDialog extends Dialog {

    private final ProductoService productoService;
    private final Producto producto;
    private final Runnable onBaja;

    private final TextArea txtMotivo = new TextArea("Motivo de la baja (opcional)");
    private final Span alertaError = new Span();

    public BajaProductoDialog(ProductoService productoService, Producto producto, Runnable onBaja) {
        this.productoService = productoService;
        this.producto = producto;
        this.onBaja = onBaja;

        setHeaderTitle("Confirmar baja de producto");
        setWidth("460px");
        setCloseOnOutsideClick(false);

        Span pregunta = new Span("¿Desea desactivar este producto? Dejará de estar disponible para nuevas ventas, "
                + "pero se conservará su historial");
        pregunta.getStyle().set("font-weight", "500");

        Span detalleProducto = new Span(producto.getCodigo() + " · " + producto.getNombre());
        detalleProducto.getStyle()
                .set("color", "#083d3b")
                .set("font-weight", "600");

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

        txtMotivo.setWidthFull();
        txtMotivo.setMaxLength(500);
        txtMotivo.setMinHeight("80px");
        txtMotivo.setHelperText("Queda registrado en la auditoría junto con el usuario que ejecuta la baja.");

        VerticalLayout contenido = new VerticalLayout(alertaError, detalleProducto, pregunta, txtMotivo);
        contenido.setPadding(false);
        contenido.setSpacing(true);
        add(contenido);

        // FA-001: Cancelar la baja lógica; el producto sigue activo
        Button btnCancelar = new Button("No, cancelar", e -> close());
        Button btnConfirmar = new Button("Sí, desactivar", e -> confirmar());
        btnConfirmar.addThemeVariants(ButtonVariant.LUMO_PRIMARY, ButtonVariant.LUMO_ERROR);

        getFooter().add(btnCancelar, btnConfirmar);
    }

    private void confirmar() {
        alertaError.setVisible(false);
        try {
            productoService.darDeBajaProducto(
                    producto.getId(), txtMotivo.getValue(), SesionHelper.obtenerNombreUsuarioActual());
            Notification ok = Notification.show(
                    "Producto " + producto.getCodigo() + " desactivado correctamente.",
                    3500, Notification.Position.TOP_END);
            ok.addThemeVariants(NotificationVariant.LUMO_SUCCESS);
            onBaja.run();
            close();
        } catch (IllegalArgumentException ex) {
            alertaError.setText(ex.getMessage());
            alertaError.setVisible(true);
        }
    }
}
