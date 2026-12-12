package com.kinetictech.sipca.view;

import com.kinetictech.sipca.model.FormatoReporte;
import com.kinetictech.sipca.model.Rol;
import com.kinetictech.sipca.model.TipoReporte;
import com.kinetictech.sipca.service.ReporteFinancieroService;
import com.kinetictech.sipca.service.ReporteFinancieroService.ArchivoReporte;
import com.kinetictech.sipca.service.ReporteFinancieroService.ExportacionFallidaException;
import com.kinetictech.sipca.service.ReporteFinancieroService.ReporteInvalidoException;
import com.kinetictech.sipca.session.SesionHelper;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.datepicker.DatePicker;
import com.vaadin.flow.component.html.Anchor;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.FlexLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.radiobutton.RadioButtonGroup;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.BeforeEnterObserver;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.server.StreamResource;
import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.util.Locale;

/**
 * Módulo de Reportes. CU-20: Reporte Financiero. El usuario elige tipo de reporte, periodo y formato
 * (PDF o XLSX); el sistema construye el archivo, audita la emisión e inicia la descarga.
 */
@Route(value = "reportes/financiero", layout = MainLayout.class)
@PageTitle("Reporte Financiero | ERP SIPCA")
public class ReporteFinancieroView extends VerticalLayout implements BeforeEnterObserver {

    private static final Locale LOCALE_MX = Locale.of("es", "MX");

    private final ReporteFinancieroService reporteService;

    private final RadioButtonGroup<TipoReporte> tipo = new RadioButtonGroup<>("Tipo de reporte");
    private final DatePicker desde = new DatePicker("Fecha inicio");
    private final DatePicker hasta = new DatePicker("Fecha fin");
    private final RadioButtonGroup<FormatoReporte> formato = new RadioButtonGroup<>("Formato de salida");
    private final Span alerta = new Span();
    private final Button btnGenerar = new Button("Generar y Exportar Reporte", VaadinIcon.DOWNLOAD.create());

    private Anchor descargaActual;

    public ReporteFinancieroView(ReporteFinancieroService reporteService) {
        this.reporteService = reporteService;

        setSizeFull();
        setPadding(true);
        setSpacing(true);
        getStyle().set("overflow", "auto");

        H2 titulo = new H2("Generar Reporte Financiero");
        titulo.getStyle().set("margin", "0").set("color", "#083d3b");
        Span leyenda = new Span("Solo se incluyen transacciones confirmadas. Cada exportación queda registrada en la bitácora de auditoría.");
        leyenda.getStyle().set("color", "#5f6b73").set("font-size", "0.9rem");

        tipo.setItems(TipoReporte.values());
        tipo.setItemLabelGenerator(TipoReporte::getEtiqueta);
        tipo.setValue(TipoReporte.VENTAS_CONSOLIDADAS);

        formato.setItems(FormatoReporte.values());
        formato.setItemLabelGenerator(FormatoReporte::getEtiqueta);
        formato.setValue(FormatoReporte.PDF);

        desde.setLocale(LOCALE_MX);
        hasta.setLocale(LOCALE_MX);
        LocalDate hoy = LocalDate.now();
        desde.setValue(hoy.minusDays(6)); // por omisión, la última semana (reporte semanal, RF-14)
        hasta.setValue(hoy);

        FlexLayout periodo = new FlexLayout(desde, hasta);
        periodo.getStyle().set("gap", "12px").set("flex-wrap", "wrap");

        alerta.setVisible(false);
        alerta.getStyle()
                .set("background-color", "#fff8e1")
                .set("border", "1px solid #f9a825")
                .set("color", "#795548")
                .set("padding", "10px 14px")
                .set("border-radius", "6px")
                .set("max-width", "520px");

        btnGenerar.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        btnGenerar.getStyle().set("background-color", "#083d3b");
        btnGenerar.addClickListener(e -> generar());

        Button btnHistorial = new Button("Ir al Historial de Ventas y Cortes", VaadinIcon.RECORDS.create(),
                e -> UI.getCurrent().navigate(HistorialView.class));

        add(titulo, leyenda, tipo, periodo, formato, alerta, new FlexLayout(btnGenerar, btnHistorial));
        getChildren().filter(c -> c instanceof FlexLayout).forEach(c -> c.getElement().getStyle().set("gap", "12px"));
    }

    @Override
    public void beforeEnter(BeforeEnterEvent event) {
        if (!SesionHelper.estaAutenticado()) {
            event.rerouteTo("inicio");
            return;
        }
        if (!SesionHelper.tieneAlgunRol(Rol.ADMIN, Rol.CONTADOR)) {
            Notification denegado = Notification.show(
                    "Acceso denegado al módulo de Reportes.", 4000, Notification.Position.TOP_END);
            denegado.addThemeVariants(NotificationVariant.LUMO_ERROR);
            event.rerouteTo(LoginView.class);
        }
    }

    // Pasos 3 a 5, con FA-001 (fechas o periodo sin datos) y FA-002 (error de archivo, se puede reintentar)
    private void generar() {
        alerta.setVisible(false);
        btnGenerar.setEnabled(false);
        try {
            ArchivoReporte archivo = reporteService.generar(
                    tipo.getValue(), desde.getValue(), hasta.getValue(), formato.getValue(),
                    SesionHelper.obtenerNombreUsuarioActual());
            iniciarDescarga(archivo);
            Notification ok = Notification.show("Reporte generado: " + archivo.nombre(), 4000,
                    Notification.Position.TOP_END);
            ok.addThemeVariants(NotificationVariant.LUMO_SUCCESS);
        } catch (ReporteInvalidoException ex) {
            mostrarAlerta(ex.getMessage()); // regresa al paso 2: el usuario corrige y vuelve a intentar
        } catch (ExportacionFallidaException ex) {
            mostrarAlerta(ex.getMessage() + ". Intente nuevamente.");
        } catch (IllegalArgumentException ex) {
            Notification error = Notification.show(ex.getMessage(), 5000, Notification.Position.TOP_END);
            error.addThemeVariants(NotificationVariant.LUMO_ERROR);
        } finally {
            btnGenerar.setEnabled(true);
        }
    }

    // Un enlace oculto con el archivo en memoria se "pulsa" desde el servidor para iniciar la descarga
    private void iniciarDescarga(ArchivoReporte archivo) {
        if (descargaActual != null) {
            remove(descargaActual);
        }
        StreamResource recurso = new StreamResource(archivo.nombre(), () -> new ByteArrayInputStream(archivo.contenido()));
        recurso.setContentType(archivo.contentType());
        descargaActual = new Anchor(recurso, "");
        descargaActual.getElement().setAttribute("download", true);
        descargaActual.getStyle().set("display", "none");
        add(descargaActual);
        descargaActual.getElement().executeJs("this.click()");
    }

    private void mostrarAlerta(String mensaje) {
        alerta.setText(mensaje);
        alerta.setVisible(true);
    }
}
