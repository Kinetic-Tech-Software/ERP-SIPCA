package com.kinetictech.sipca.view;

import com.kinetictech.sipca.model.Producto;
import com.kinetictech.sipca.model.Rol;
import com.kinetictech.sipca.model.TipoProducto;
import com.kinetictech.sipca.service.EntradaAlmacenService;
import com.kinetictech.sipca.service.InventarioService;
import com.kinetictech.sipca.service.ProductoService;
import com.kinetictech.sipca.session.SesionHelper;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.combobox.ComboBox;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.grid.GridVariant;
import com.vaadin.flow.component.html.H2;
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
import java.math.BigDecimal;
import java.util.Locale;
import org.springframework.data.domain.Page;

@Route(value = "inventario", layout = MainLayout.class)
@PageTitle("Consulta de Inventario | ERP SIPCA")
public class InventarioView extends VerticalLayout implements BeforeEnterObserver {

    private final InventarioService inventarioService;
    private final ProductoService productoService;
    private final EntradaAlmacenService entradaAlmacenService;
    private final boolean esAdmin;

    private final Grid<Producto> tabla = new Grid<>(Producto.class, false);
    private final TextField filtroBusqueda = new TextField("Buscar");
    private final ComboBox<TipoProducto> filtroCategoria = new ComboBox<>("Categoría");
    private final ComboBox<String> filtroEstado = new ComboBox<>("Estado");
    private final ComboBox<Integer> selectorTamano = new ComboBox<>("Por página");

    private final Span avisoSinResultados = new Span(
            "No se encontraron productos con los criterios ingresados");
    private final Span infoPaginacion = new Span();
    private final Button btnAnterior = new Button("Anterior", VaadinIcon.ANGLE_LEFT.create());
    private final Button btnSiguiente = new Button("Siguiente", VaadinIcon.ANGLE_RIGHT.create());

    private int paginaActual = 0;
    private int totalPaginas = 1;

    public InventarioView(
            InventarioService inventarioService,
            ProductoService productoService,
            EntradaAlmacenService entradaAlmacenService) {
        this.inventarioService = inventarioService;
        this.productoService = productoService;
        this.entradaAlmacenService = entradaAlmacenService;
        this.esAdmin = SesionHelper.esAdmin();

        setSizeFull();
        setPadding(true);
        setSpacing(true);

        HorizontalLayout cabecera = construirCabecera();
        HorizontalLayout barraFiltros = construirBarraFiltros();
        configurarTabla();
        HorizontalLayout barraPaginacion = construirBarraPaginacion();

        avisoSinResultados.setVisible(false);
        avisoSinResultados.getStyle()
                .set("background-color", "#fff8e1")
                .set("border", "1px solid #f9a825")
                .set("color", "#795548")
                .set("padding", "10px 14px")
                .set("border-radius", "6px")
                .set("width", "100%")
                .set("box-sizing", "border-box");

        add(cabecera, barraFiltros, avisoSinResultados, tabla, barraPaginacion);
        actualizarTabla();
    }

    @Override
    public void beforeEnter(BeforeEnterEvent event) {
        if (!SesionHelper.estaAutenticado()) {
            event.rerouteTo("inicio");
        }
        if (!SesionHelper.tieneAlgunRol(Rol.ADMIN, Rol.VENDEDOR_VITRINA, Rol.CONTADOR)) {
            Notification alerta = Notification.show(
                    "Acceso denegado al módulo de Inventario.",
                    4000,
                    Notification.Position.TOP_END);
            alerta.addThemeVariants(NotificationVariant.LUMO_ERROR);
            event.rerouteTo(LoginView.class);
        }
    }

    private HorizontalLayout construirCabecera() {
        H2 titulo = new H2("Catálogo de Inventario");
        titulo.getStyle().set("margin", "0").set("color", "#083d3b");

        HorizontalLayout cabecera = new HorizontalLayout(titulo);
        cabecera.setWidthFull();
        cabecera.setAlignItems(Alignment.CENTER);
        cabecera.expand(titulo);

        // CU-06: Botones administrativos solo para ADMIN (Vitrina y Contador son solo lectura)
        if (esAdmin) {
            Button btnRegistrar = new Button("Registrar Producto", VaadinIcon.PLUS.create(),
                    e -> abrirFormularioProducto(null)); // CU-07
            btnRegistrar.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
            btnRegistrar.getStyle().set("background-color", "#083d3b");

            Button btnEntrada = new Button("Registrar Entrada", VaadinIcon.TRUCK.create(),
                    e -> abrirEntradaAlmacen()); // CU-10
            btnEntrada.addThemeVariants(ButtonVariant.LUMO_CONTRAST);

            cabecera.add(btnRegistrar, btnEntrada);
        }

        return cabecera;
    }

    private HorizontalLayout construirBarraFiltros() {
        filtroBusqueda.setPlaceholder("Código o nombre del producto...");
        filtroBusqueda.setClearButtonVisible(true);
        filtroBusqueda.setValueChangeMode(ValueChangeMode.LAZY);
        filtroBusqueda.setWidth("280px");
        filtroBusqueda.addValueChangeListener(e -> {
            paginaActual = 0;
            actualizarTabla();
        });

        filtroCategoria.setItems(TipoProducto.values());
        filtroCategoria.setItemLabelGenerator(TipoProducto::getEtiqueta);
        filtroCategoria.setPlaceholder("Todas");
        filtroCategoria.setClearButtonVisible(true);
        filtroCategoria.setWidth("180px");
        filtroCategoria.addValueChangeListener(e -> {
            paginaActual = 0;
            actualizarTabla();
        });

        filtroEstado.setItems("Todos", "Activos", "Inactivos");
        filtroEstado.setValue("Todos");
        filtroEstado.setWidth("150px");
        filtroEstado.addValueChangeListener(e -> {
            paginaActual = 0;
            actualizarTabla();
        });

        selectorTamano.setItems(5, 10, 20);
        selectorTamano.setValue(5);
        selectorTamano.setWidth("120px");
        selectorTamano.addValueChangeListener(e -> {
            paginaActual = 0;
            actualizarTabla();
        });

        Button btnLimpiar = new Button("Limpiar filtros", VaadinIcon.REFRESH.create(), e -> {
            filtroBusqueda.clear();
            filtroCategoria.clear();
            filtroEstado.setValue("Todos");
            paginaActual = 0;
            actualizarTabla();
        });

        HorizontalLayout barra = new HorizontalLayout(
                filtroBusqueda, filtroCategoria, filtroEstado, selectorTamano, btnLimpiar);
        barra.setAlignItems(Alignment.END);
        barra.setWidthFull();
        return barra;
    }

    private void configurarTabla() {
        tabla.addThemeVariants(GridVariant.LUMO_ROW_STRIPES);
        tabla.setSizeFull();

        tabla.addColumn(Producto::getCodigo)
                .setHeader("Código")
                .setAutoWidth(true)
                .setFlexGrow(0);

        tabla.addColumn(Producto::getNombre)
                .setHeader("Producto")
                .setSortable(true)
                .setAutoWidth(true);

        tabla.addColumn(p -> p.getTipo() != null ? p.getTipo().getEtiqueta() : "-")
                .setHeader("Categoría")
                .setAutoWidth(true)
                .setFlexGrow(0);

        tabla.addColumn(Producto::getPresentacion)
                .setHeader("Presentación / Unidad")
                .setAutoWidth(true);

        tabla.addColumn(p -> p.getPrecioVenta() != null
                        ? String.format(Locale.US, "$ %,.2f", p.getPrecioVenta())
                        : "$ 0.00")
                .setHeader("Precio de venta")
                .setAutoWidth(true)
                .setFlexGrow(0);

        tabla.addComponentColumn(this::crearEtiquetaStock)
                .setHeader("Existencia actual")
                .setAutoWidth(true)
                .setFlexGrow(0);

        tabla.addComponentColumn(this::crearEtiquetaEstado)
                .setHeader("Estado")
                .setAutoWidth(true)
                .setFlexGrow(0);

        if (esAdmin) {
            tabla.addComponentColumn(producto -> {
                Button btnEditar = new Button("Editar", VaadinIcon.EDIT.create(),
                        e -> abrirFormularioProducto(producto)); // CU-08
                btnEditar.addThemeVariants(ButtonVariant.LUMO_SMALL);

                Button btnEliminar = new Button("Eliminar", VaadinIcon.TRASH.create(),
                        e -> abrirBajaProducto(producto)); // CU-09
                btnEliminar.addThemeVariants(ButtonVariant.LUMO_SMALL, ButtonVariant.LUMO_ERROR);
                btnEliminar.setEnabled(Boolean.TRUE.equals(producto.getActivo()));

                return new HorizontalLayout(btnEditar, btnEliminar);
            }).setHeader("Acciones").setAutoWidth(true).setFlexGrow(0).setFrozenToEnd(true);
        }
    }

    private Span crearEtiquetaStock(Producto producto) {
        BigDecimal stock = producto.getStockActual();
        String texto = stock.stripTrailingZeros().toPlainString();

        String fondo;
        String color;
        if (stock.compareTo(BigDecimal.ZERO) <= 0) {
            fondo = "#ffebee";
            color = "#c62828";
            texto = "0 (Sin stock)";
        } else if (producto.tieneStockBajo()) {
            fondo = "#fff3e0";
            color = "#e65100";
            texto = texto + " (Pocas)";
        } else {
            fondo = "#e8f5e9";
            color = "#2e7d32";
        }

        Span badge = new Span(texto);
        badge.getStyle()
                .set("padding", "4px 10px")
                .set("border-radius", "12px")
                .set("font-size", "0.8rem")
                .set("font-weight", "600")
                .set("background-color", fondo)
                .set("color", color);
        return badge;
    }

    private Span crearEtiquetaEstado(Producto producto) {
        boolean activo = Boolean.TRUE.equals(producto.getActivo());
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

    private HorizontalLayout construirBarraPaginacion() {
        btnAnterior.addClickListener(e -> {
            if (paginaActual > 0) {
                paginaActual--;
                actualizarTabla();
            }
        });

        btnSiguiente.setIconAfterText(true);
        btnSiguiente.addClickListener(e -> {
            if (paginaActual + 1 < totalPaginas) {
                paginaActual++;
                actualizarTabla();
            }
        });

        infoPaginacion.getStyle()
                .set("font-size", "0.9rem")
                .set("color", "#455a64");

        HorizontalLayout barra = new HorizontalLayout(btnAnterior, infoPaginacion, btnSiguiente);
        barra.setWidthFull();
        barra.setAlignItems(Alignment.CENTER);
        barra.setJustifyContentMode(JustifyContentMode.BETWEEN);
        return barra;
    }

    private void actualizarTabla() {
        Boolean estadoFiltro = null;
        if ("Activos".equals(filtroEstado.getValue())) {
            estadoFiltro = true;
        } else if ("Inactivos".equals(filtroEstado.getValue())) {
            estadoFiltro = false;
        }

        int tamano = selectorTamano.getValue() != null ? selectorTamano.getValue() : 5;
        Page<Producto> pagina = inventarioService.consultarInventario(
                filtroBusqueda.getValue(),
                filtroCategoria.getValue(),
                estadoFiltro,
                paginaActual,
                tamano);

        tabla.setItems(pagina.getContent());
        totalPaginas = Math.max(pagina.getTotalPages(), 1);

        boolean sinDatos = pagina.isEmpty();
        avisoSinResultados.setVisible(sinDatos);

        btnAnterior.setEnabled(pagina.hasPrevious());
        btnSiguiente.setEnabled(pagina.hasNext());
        infoPaginacion.setText(
                "Página " + (paginaActual + 1) + " de " + totalPaginas
                        + " · " + pagina.getTotalElements() + " producto(s) encontrado(s)");
    }

    // CU-07 (producto == null) y CU-08 (producto existente): al guardar se refresca el catálogo (CU-06)
    private void abrirFormularioProducto(Producto producto) {
        new ProductoFormDialog(productoService, producto, this::actualizarTabla).open();
    }

    // CU-09: confirmación de baja lógica; al confirmar se refresca el catálogo (CU-06)
    private void abrirBajaProducto(Producto producto) {
        new BajaProductoDialog(productoService, producto, this::actualizarTabla).open();
    }

    // CU-10: al confirmar la entrada se refrescan las existencias del catálogo (CU-06)
    private void abrirEntradaAlmacen() {
        new EntradaAlmacenDialog(entradaAlmacenService, this::actualizarTabla).open();
    }
}
