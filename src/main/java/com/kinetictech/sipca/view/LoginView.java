package com.kinetictech.sipca.view;

import com.kinetictech.sipca.model.Rol;
import com.kinetictech.sipca.model.Usuario;
import com.kinetictech.sipca.repository.UsuarioRepository;
import com.kinetictech.sipca.session.SesionHelper;
import com.vaadin.flow.component.Key;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.html.H1;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.PasswordField;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.BeforeEnterObserver;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.router.RouteAlias;
import java.util.Optional;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

@Route("")
@RouteAlias("login")
@PageTitle("Iniciar Sesión | ERP SIPCA")
public class LoginView extends VerticalLayout implements BeforeEnterObserver {

    private final UsuarioRepository usuarioRepository;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    private final TextField txtUsuario = new TextField("Usuario");
    private final PasswordField txtContrasena = new PasswordField("Contraseña");
    private final Span alertaError = new Span();

    public LoginView(UsuarioRepository usuarioRepository) {
        this.usuarioRepository = usuarioRepository;

        setSizeFull();
        setAlignItems(Alignment.CENTER);
        setJustifyContentMode(JustifyContentMode.CENTER);
        getStyle().set("background-color", "#eef3f5");

        VerticalLayout tarjeta = new VerticalLayout();
        tarjeta.setWidth("380px");
        tarjeta.setPadding(true);
        tarjeta.setSpacing(true);
        tarjeta.setAlignItems(Alignment.STRETCH);
        tarjeta.getStyle()
                .set("background-color", "#ffffff")
                .set("border", "2px solid #083d3b")
                .set("border-radius", "8px")
                .set("box-shadow", "0 4px 12px rgba(0, 0, 0, 0.08)");

        Span marca = new Span("ERP SIPCA · KINETIC TECH");
        marca.getStyle()
                .set("text-align", "center")
                .set("font-weight", "600")
                .set("color", "#083d3b")
                .set("font-size", "0.9rem");

        H1 titulo = new H1("LOGIN");
        titulo.getStyle()
                .set("text-align", "center")
                .set("margin", "0")
                .set("color", "#083d3b");

        alertaError.setVisible(false);
        alertaError.getStyle()
                .set("background-color", "#fdecec")
                .set("border", "1px solid #d32f2f")
                .set("color", "#b71c1c")
                .set("padding", "10px")
                .set("border-radius", "4px")
                .set("font-size", "0.9rem");

        txtUsuario.setRequiredIndicatorVisible(true);
        txtUsuario.setWidthFull();

        txtContrasena.setRequiredIndicatorVisible(true);
        txtContrasena.setWidthFull();

        Button btnIngresar = new Button("INGRESAR", e -> autenticar());
        btnIngresar.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        btnIngresar.setWidthFull();
        btnIngresar.addClickShortcut(Key.ENTER);
        btnIngresar.getStyle()
                .set("background-color", "#083d3b")
                .set("margin-top", "8px");

        Paragraph nota = new Paragraph(
                "Cada usuario entra con su rol (Vendedor, Cajero, Administrador o Contador) y solo ve lo que le corresponde.");
        nota.getStyle()
                .set("font-size", "0.8rem")
                .set("color", "#5f6b73")
                .set("text-align", "center")
                .set("margin", "8px 0 0 0");

        tarjeta.add(marca, titulo, alertaError, txtUsuario, txtContrasena, btnIngresar, nota);
        add(tarjeta);
    }

    @Override
    public void beforeEnter(BeforeEnterEvent event) {
        if (SesionHelper.estaAutenticado()) {
            redirigirSegunRol(SesionHelper.obtenerUsuarioActual(), event);
        }
    }

    private void autenticar() {
        String nombreUsuario = txtUsuario.getValue() != null ? txtUsuario.getValue().trim() : "";
        String contrasena = txtContrasena.getValue() != null ? txtContrasena.getValue() : "";

        if (nombreUsuario.isEmpty() || contrasena.isEmpty()) {
            mostrarError("Ingrese su usuario y contraseña.");
            return;
        }

        Optional<Usuario> encontrado = usuarioRepository.findByNombreUsuario(nombreUsuario);
        if (encontrado.isEmpty()) {
            mostrarError("Usuario o contraseña incorrectos.");
            txtContrasena.clear();
            return;
        }

        Usuario usuario = encontrado.get();
        if (!Boolean.TRUE.equals(usuario.getActivo())
                || usuario.estaBloqueado()
                || !passwordEncoder.matches(contrasena, usuario.getContrasenaHash())) {
            mostrarError("Usuario o contraseña incorrectos.");
            txtContrasena.clear();
            return;
        }

        SesionHelper.iniciarSesion(usuario);
        alertaError.setVisible(false);
        UI.getCurrent().navigate(rutaPorRol(usuario.getRol()));
    }

    private void redirigirSegunRol(Usuario usuario, BeforeEnterEvent event) {
        event.forwardTo(rutaPorRol(usuario.getRol()));
    }

    private String rutaPorRol(Rol rol) {
        return switch (rol) {
            case ADMIN -> "usuarios";
            case VENDEDOR_VITRINA, CONTADOR -> "inventario";
            case CAJERO -> "caja";
            case PRODUCCION -> "produccion";
        };
    }

    private void mostrarError(String mensaje) {
        alertaError.setText(mensaje);
        alertaError.setVisible(true);
    }
}