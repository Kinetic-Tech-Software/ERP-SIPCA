package com.kinetictech.sipca.view;

import com.kinetictech.sipca.model.Rol;
import com.kinetictech.sipca.model.Usuario;
import com.kinetictech.sipca.service.UsuarioService;
import com.kinetictech.sipca.session.SesionHelper;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.checkbox.Checkbox;
import com.vaadin.flow.component.combobox.ComboBox;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.PasswordField;
import com.vaadin.flow.component.textfield.TextField;

public class UsuarioFormDialog extends Dialog {

    private final UsuarioService usuarioService;
    private final Usuario usuarioEditar;
    private final Runnable onGuardado;

    private final TextField txtNombreCompleto = new TextField("Nombre completo");
    private final TextField txtNombreUsuario = new TextField("Nombre de usuario");
    private final PasswordField txtContrasena = new PasswordField();
    private final ComboBox<Rol> cmbRol = new ComboBox<>("Rol");
    private final Checkbox chkActivo = new Checkbox("Cuenta activa");
    private final Span alertaError = new Span();

    public UsuarioFormDialog(UsuarioService usuarioService, Usuario usuarioEditar, Runnable onGuardado) {
        this.usuarioService = usuarioService;
        this.usuarioEditar = usuarioEditar;
        this.onGuardado = onGuardado;

        boolean esEdicion = usuarioEditar != null;
        setHeaderTitle(esEdicion ? "Editar Usuario" : "Crear Nuevo Usuario");
        setWidth("460px");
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

        txtNombreCompleto.setRequiredIndicatorVisible(true);
        txtNombreCompleto.setWidthFull();
        txtNombreCompleto.setMaxLength(100);

        txtNombreUsuario.setRequiredIndicatorVisible(true);
        txtNombreUsuario.setWidthFull();
        txtNombreUsuario.setMaxLength(50);

        txtContrasena.setWidthFull();
        if (esEdicion) {
            txtContrasena.setLabel("Nueva contraseña (opcional)");
            txtContrasena.setHelperText("Déjalo vacío para mantener la contraseña actual.");
        } else {
            txtContrasena.setLabel("Contraseña");
            txtContrasena.setRequiredIndicatorVisible(true);
            txtContrasena.setHelperText("Mínimo 8 caracteres, una mayúscula, una minúscula y un número.");
        }

        cmbRol.setItems(Rol.values());
        cmbRol.setItemLabelGenerator(Rol::getEtiqueta);
        cmbRol.setRequiredIndicatorVisible(true);
        cmbRol.setWidthFull();

        chkActivo.setVisible(esEdicion);

        if (esEdicion) {
            txtNombreCompleto.setValue(usuarioEditar.getNombreCompleto());
            txtNombreUsuario.setValue(usuarioEditar.getNombreUsuario());
            cmbRol.setValue(usuarioEditar.getRol());
            chkActivo.setValue(Boolean.TRUE.equals(usuarioEditar.getActivo()));
        }

        VerticalLayout formulario = new VerticalLayout(
                alertaError,
                txtNombreCompleto,
                txtNombreUsuario,
                txtContrasena,
                cmbRol,
                chkActivo);
        formulario.setPadding(false);
        formulario.setSpacing(true);
        add(formulario);

        // CU-04 FA-001: Cancelar descarta cambios sin modificar nada
        Button btnCancelar = new Button("Cancelar", e -> close());
        Button btnGuardar = new Button("Guardar", e -> guardar(esEdicion));
        btnGuardar.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        btnGuardar.getStyle().set("background-color", "#083d3b");

        getFooter().add(btnCancelar, btnGuardar);
    }

    private void guardar(boolean esEdicion) {
        alertaError.setVisible(false);
        try {
            if (esEdicion) {
                usuarioService.editarUsuario(
                        usuarioEditar.getId(),
                        txtNombreCompleto.getValue(),
                        txtNombreUsuario.getValue(),
                        txtContrasena.getValue(),
                        cmbRol.getValue(),
                        Boolean.TRUE.equals(chkActivo.getValue()),
                        SesionHelper.obtenerNombreUsuarioActual());
                notificarExito("Usuario actualizado correctamente.");
            } else {
                usuarioService.crearUsuario(
                        txtNombreCompleto.getValue(),
                        txtNombreUsuario.getValue(),
                        txtContrasena.getValue(),
                        cmbRol.getValue());
                notificarExito("Usuario registrado correctamente.");
            }
            onGuardado.run();
            close();
        } catch (IllegalArgumentException ex) {
            alertaError.setText(ex.getMessage());
            alertaError.setVisible(true);
        }
    }

    private void notificarExito(String mensaje) {
        Notification notificacion = Notification.show(mensaje, 3500, Notification.Position.TOP_END);
        notificacion.addThemeVariants(NotificationVariant.LUMO_SUCCESS);
    }
}