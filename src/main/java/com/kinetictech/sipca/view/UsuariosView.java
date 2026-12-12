package com.kinetictech.sipca.view;

import com.kinetictech.sipca.model.Rol;
import com.kinetictech.sipca.model.Usuario;
import com.kinetictech.sipca.service.UsuarioService;
import com.kinetictech.sipca.session.SesionHelper;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.combobox.ComboBox;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.grid.GridVariant;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.data.value.ValueChangeMode;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.BeforeEnterObserver;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import java.time.format.DateTimeFormatter;
import java.util.List;

@Route(value = "usuarios", layout = MainLayout.class)
@PageTitle("Gestión de Usuarios | ERP SIPCA")
public class UsuariosView extends VerticalLayout implements BeforeEnterObserver {

    private static final DateTimeFormatter FORMATO_FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private final UsuarioService usuarioService;
    private final Grid<Usuario> tabla = new Grid<>(Usuario.class, false);
    private final TextField filtroBusqueda = new TextField("Buscar");
    private final ComboBox<Rol> filtroRol = new ComboBox<>("Rol");
    private final ComboBox<String> filtroEstado = new ComboBox<>("Estado");
    private final Span contadorResultados = new Span();

    public UsuariosView(UsuarioService usuarioService) {
        this.usuarioService = usuarioService;

        setSizeFull();
        setPadding(true);
        setSpacing(true);

        H2 titulo = new H2("Gestión de Usuarios");
        titulo.getStyle().set("margin", "0").set("color", "#083d3b");

        Button btnCrear = new Button("Crear Nuevo Usuario", VaadinIcon.PLUS.create(),
                e -> abrirFormulario(null));
        btnCrear.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        btnCrear.getStyle().set("background-color", "#083d3b");

        HorizontalLayout cabecera = new HorizontalLayout(titulo, btnCrear);
        cabecera.setWidthFull();
        cabecera.setAlignItems(Alignment.CENTER);
        cabecera.expand(titulo);

        HorizontalLayout barraFiltros = construirBarraFiltros();
        configurarTabla();

        contadorResultados.getStyle()
                .set("font-size", "0.85rem")
                .set("color", "#5f6b73");

        add(cabecera, barraFiltros, contadorResultados, tabla);
        actualizarTabla();
    }

    @Override
    public void beforeEnter(BeforeEnterEvent event) {
        if (!SesionHelper.estaAutenticado()) {
            event.rerouteTo(LoginView.class);
            return;
        }
        if (!SesionHelper.esAdmin()) {
            Notification alerta = Notification.show(
                    "Acceso denegado: solo el Administrador puede gestionar usuarios.",
                    4000,
                    Notification.Position.TOP_END);
            alerta.addThemeVariants(NotificationVariant.LUMO_ERROR);
            event.rerouteTo("inicio");        }
    }

    private HorizontalLayout construirBarraFiltros() {
        filtroBusqueda.setPlaceholder("Nombre completo o usuario...");
        filtroBusqueda.setClearButtonVisible(true);
        filtroBusqueda.setValueChangeMode(ValueChangeMode.LAZY);
        filtroBusqueda.setWidth("280px");
        filtroBusqueda.addValueChangeListener(e -> actualizarTabla());

        filtroRol.setItems(Rol.values());
        filtroRol.setItemLabelGenerator(Rol::getEtiqueta);
        filtroRol.setPlaceholder("Todos los roles");
        filtroRol.setClearButtonVisible(true);
        filtroRol.setWidth("210px");
        filtroRol.addValueChangeListener(e -> actualizarTabla());

        filtroEstado.setItems("Todos", "Activos", "Inactivos");
        filtroEstado.setValue("Todos");
        filtroEstado.setWidth("160px");
        filtroEstado.addValueChangeListener(e -> actualizarTabla());

        Button btnLimpiar = new Button("Limpiar filtros", VaadinIcon.REFRESH.create(), e -> {
            filtroBusqueda.clear();
            filtroRol.clear();
            filtroEstado.setValue("Todos");
            actualizarTabla();
        });

        HorizontalLayout barra = new HorizontalLayout(filtroBusqueda, filtroRol, filtroEstado, btnLimpiar);
        barra.setAlignItems(Alignment.END);
        barra.setWidthFull();
        return barra;
    }

    private void configurarTabla() {
        tabla.addThemeVariants(GridVariant.LUMO_ROW_STRIPES);
        tabla.setSizeFull();

        tabla.addColumn(Usuario::getId)
                .setHeader("ID")
                .setAutoWidth(true)
                .setFlexGrow(0);

        tabla.addColumn(Usuario::getNombreCompleto)
                .setHeader("Nombre completo")
                .setSortable(true)
                .setAutoWidth(true);

        tabla.addColumn(Usuario::getNombreUsuario)
                .setHeader("Usuario")
                .setSortable(true)
                .setAutoWidth(true);

        tabla.addColumn(u -> u.getRol() != null ? u.getRol().getEtiqueta() : "-")
                .setHeader("Rol")
                .setSortable(true)
                .setAutoWidth(true);

        tabla.addComponentColumn(this::crearEtiquetaEstado)
                .setHeader("Estado")
                .setAutoWidth(true)
                .setFlexGrow(0);

        tabla.addColumn(u -> u.getFechaCreacion() != null ? u.getFechaCreacion().format(FORMATO_FECHA) : "-")
                .setHeader("Fecha de creación")
                .setAutoWidth(true);

        tabla.addComponentColumn(usuario -> {
            Button btnEditar = new Button("Editar", VaadinIcon.EDIT.create(), e -> abrirFormulario(usuario));
            btnEditar.addThemeVariants(ButtonVariant.LUMO_SMALL);

            Button btnBorrar = new Button("Borrar", VaadinIcon.TRASH.create(), e -> confirmarEliminacion(usuario));
            btnBorrar.addThemeVariants(ButtonVariant.LUMO_SMALL, ButtonVariant.LUMO_ERROR);
            btnBorrar.setEnabled(Boolean.TRUE.equals(usuario.getActivo()));

            return new HorizontalLayout(btnEditar, btnBorrar);
        }).setHeader("Acciones").setAutoWidth(true).setFlexGrow(0);
    }

    private Span crearEtiquetaEstado(Usuario usuario) {
        boolean activo = Boolean.TRUE.equals(usuario.getActivo());
        Span badge = new Span(activo ? "Activo" : "Inactivo");
        badge.getStyle()
                .set("padding", "4px 10px")
                .set("border-radius", "12px")
                .set("font-size", "0.8rem")
                .set("font-weight", "600")
                .set("background-color", activo ? "#e8f5e9" : "#ffebee")
                .set("color", activo ? "#2e7d32" : "#c62828");
        return badge;
    }

    private void abrirFormulario(Usuario usuario) {
        UsuarioFormDialog dialogo = new UsuarioFormDialog(usuarioService, usuario, this::actualizarTabla);
        dialogo.open();
    }

    // CU-05: Diálogo de confirmación para baja lógica
    private void confirmarEliminacion(Usuario usuario) {
        Dialog dialogo = new Dialog();
        dialogo.setHeaderTitle("Confirmar eliminación");
        dialogo.setCloseOnOutsideClick(false);

        Paragraph mensaje = new Paragraph(
                "¿Está seguro de eliminar este usuario? (" + usuario.getNombreCompleto()
                        + " - " + usuario.getNombreUsuario()
                        + "). Su cuenta pasará a estado Inactivo para conservar el historial de auditoría.");
        dialogo.add(mensaje);

        Button btnNo = new Button("No", e -> dialogo.close());
        Button btnSi = new Button("Sí", e -> {
            try {
                usuarioService.desactivarUsuario(usuario.getId(), SesionHelper.obtenerNombreUsuarioActual());
                Notification ok = Notification.show(
                        "Usuario desactivado correctamente.",
                        3500,
                        Notification.Position.TOP_END);
                ok.addThemeVariants(NotificationVariant.LUMO_SUCCESS);
                actualizarTabla();
                dialogo.close();
            } catch (IllegalArgumentException ex) {
                Notification err = Notification.show(
                        ex.getMessage(),
                        4000,
                        Notification.Position.TOP_END);
                err.addThemeVariants(NotificationVariant.LUMO_ERROR);
                dialogo.close();
            }
        });
        btnSi.addThemeVariants(ButtonVariant.LUMO_PRIMARY, ButtonVariant.LUMO_ERROR);

        dialogo.getFooter().add(btnNo, btnSi);
        dialogo.open();
    }

    private void actualizarTabla() {
        Boolean estadoFiltro = null;
        if ("Activos".equals(filtroEstado.getValue())) {
            estadoFiltro = true;
        } else if ("Inactivos".equals(filtroEstado.getValue())) {
            estadoFiltro = false;
        }

        List<Usuario> usuarios = usuarioService.listarUsuarios(
                filtroBusqueda.getValue(),
                filtroRol.getValue(),
                estadoFiltro);

        tabla.setItems(usuarios);
        contadorResultados.setText("Mostrando " + usuarios.size() + " usuario(s).");
    }
}