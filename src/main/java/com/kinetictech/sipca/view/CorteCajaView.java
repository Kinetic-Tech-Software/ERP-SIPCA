package com.kinetictech.sipca.view;

import com.kinetictech.sipca.model.Rol;
import com.kinetictech.sipca.service.CorteCajaService;
import com.kinetictech.sipca.service.CorteCajaService.CorteInvalidoException;
import com.kinetictech.sipca.service.CorteCajaService.ReporteTurno;
import com.kinetictech.sipca.service.CorteCajaService.SinTurnoException;
import com.kinetictech.sipca.session.SesionHelper;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.Hr;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.FlexComponent.JustifyContentMode;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.BigDecimalField;
import com.vaadin.flow.data.value.ValueChangeMode;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.BeforeEnterObserver;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import java.math.BigDecimal;

/**
 * MO_03 - Caja. CU-16: Corte de Caja. Muestra el resumen del turno (fondo inicial, ventas por
 * método de pago, retiros/devoluciones y efectivo esperado), permite capturar el efectivo contado
 * para ver el cuadre, pide confirmación definitiva y al cerrar genera el reporte imprimible.
 */
@Route(value = "caja/corte", layout = MainLayout.class)
@PageTitle("Corte de Caja | ERP SIPCA")
public class CorteCajaView extends VerticalLayout implements BeforeEnterObserver {

    private final CorteCajaService corteService;

    private final BigDecimalField txtContado = new BigDecimalField("Efectivo contado en caja (opcional)");
    private final Span lblDiferencia = new Span();
    private final Span alertaError = new Span();

    private ReporteTurno resumen;

    public CorteCajaView(CorteCajaService corteService) {
        this.corteService = corteService;
        setPadding(true);
        setSpacing(true);
        setMaxWidth("720px");
        getStyle().set("overflow", "auto");
    }

    @Override
    public void beforeEnter(BeforeEnterEvent event) {
        if (!SesionHelper.estaAutenticado()) {
            event.rerouteTo("inicio");
            return;
        }
        if (!SesionHelper.tieneAlgunRol(Rol.CAJERO)) {
            Notification alerta = Notification.show(
                    "Acceso denegado al módulo de Caja.", 4000, Notification.Position.TOP_END);
            alerta.addThemeVariants(NotificationVariant.LUMO_ERROR);
            event.rerouteTo(LoginView.class);
            return;
        }
        try {
            resumen = corteService.consultarResumen(SesionHelper.obtenerNombreUsuarioActual());
        } catch (SinTurnoException ex) {
            // Precondición: sin turno abierto no hay corte; se envía a abrir turno (CU-13)
            event.forwardTo(CajaView.class);
            return;
        }
        mostrarResumen();
    }

    // CU-16 pasos 1 y 2
    private void mostrarResumen() {
        removeAll();

        H2 titulo = new H2("Corte de Caja / Cerrar Turno");
        titulo.getStyle().set("margin", "0").set("color", "#083d3b");

        Paragraph indicacion = new Paragraph(
                "Revise el resumen del turno y compare el efectivo físico con el calculado por el sistema.");
        indicacion.getStyle().set("color", "#5f6b73").set("margin", "0");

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

        // Paso 3: cuadre físico contra el cálculo del sistema
        txtContado.setPrefixComponent(new Span("$"));
        txtContado.setValueChangeMode(ValueChangeMode.EAGER);
        txtContado.setWidth("320px");
        txtContado.setHelperText("Cuente el efectivo del cajón e ingréselo para ver el sobrante o faltante");
        txtContado.addValueChangeListener(e -> actualizarDiferencia());
        lblDiferencia.getStyle().set("font-weight", "600");
        actualizarDiferencia();

        // Paso 3: "Confirmar Cierre de Turno"
        Button btnCerrar = new Button("Confirmar Cierre de Turno", VaadinIcon.LOCK.create(), e -> pedirConfirmacion());
        btnCerrar.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        btnCerrar.getStyle().set("background-color", "#083d3b");
        Button btnVolver = new Button("Volver a Cobros", VaadinIcon.ARROW_LEFT.create(),
                e -> UI.getCurrent().navigate(BandejaCobrosView.class));

        HorizontalLayout acciones = new HorizontalLayout(btnCerrar, btnVolver);

        add(titulo, indicacion, alertaError, construirReporte(resumen), txtContado, lblDiferencia, acciones);
    }

    private void actualizarDiferencia() {
        BigDecimal contado = txtContado.getValue();
        if (contado == null) {
            lblDiferencia.setText("");
            return;
        }
        BigDecimal diferencia = contado.subtract(resumen.efectivoEsperado());
        if (diferencia.signum() == 0) {
            lblDiferencia.setText("La caja cuadra: no hay diferencia.");
            lblDiferencia.getStyle().set("color", "#1b5e20");
        } else if (diferencia.signum() > 0) {
            lblDiferencia.setText("Sobrante: " + Formato.moneda(diferencia));
            lblDiferencia.getStyle().set("color", "#e65100");
        } else {
            lblDiferencia.setText("Faltante: " + Formato.moneda(diferencia.abs()));
            lblDiferencia.getStyle().set("color", "#b71c1c");
        }
    }

    // CU-16 paso 4: confirmación definitiva; "Cancelar" cierra el modal sin finalizar el turno (FA-001)
    private void pedirConfirmacion() {
        alertaError.setVisible(false);
        txtContado.setInvalid(false);

        Dialog dialogo = new Dialog();
        dialogo.setHeaderTitle("¿Cerrar el turno?");
        dialogo.setWidth("440px");
        dialogo.setCloseOnOutsideClick(false);

        Paragraph aviso = new Paragraph(
                "Al cerrar el turno no se podrán registrar más cobros en él. "
                        + "Los pedidos que tenga abiertos para cobro regresarán a la bandeja.");
        aviso.getStyle().set("margin", "0");
        dialogo.add(aviso);

        Button btnCancelar = new Button("Cancelar", e -> dialogo.close());
        // Paso 5
        Button btnConfirmar = new Button("Sí, cerrar turno", VaadinIcon.LOCK.create());
        btnConfirmar.addThemeVariants(ButtonVariant.LUMO_PRIMARY, ButtonVariant.LUMO_ERROR);
        btnConfirmar.setDisableOnClick(true);
        btnConfirmar.addClickListener(e -> {
            dialogo.close();
            cerrarTurno();
        });
        dialogo.getFooter().add(btnCancelar, btnConfirmar);
        dialogo.open();
    }

    // CU-16 paso 6
    private void cerrarTurno() {
        try {
            ReporteTurno reporte = corteService.cerrarTurno(
                    txtContado.getValue(), SesionHelper.obtenerNombreUsuarioActual());
            Notification ok = Notification.show(
                    "Turno #" + reporte.idTurno() + " cerrado.", 4000, Notification.Position.TOP_END);
            ok.addThemeVariants(NotificationVariant.LUMO_SUCCESS);
            mostrarReporteFinal(reporte);
        } catch (CorteInvalidoException ex) {
            txtContado.setInvalid(true);
            txtContado.setErrorMessage(ex.getMessage());
            alertaError.setText(ex.getMessage());
            alertaError.setVisible(true);
        } catch (SinTurnoException ex) {
            Notification aviso = Notification.show(ex.getMessage(), 4000, Notification.Position.TOP_END);
            aviso.addThemeVariants(NotificationVariant.LUMO_WARNING);
            UI.getCurrent().navigate(CajaView.class);
        } catch (IllegalArgumentException ex) {
            alertaError.setText(ex.getMessage());
            alertaError.setVisible(true);
        }
    }

    // Reporte imprimible de "Corte de Caja (Reporte de Turno)"
    private void mostrarReporteFinal(ReporteTurno reporte) {
        removeAll();

        H2 titulo = new H2("Turno cerrado");
        titulo.getStyle().set("margin", "0").set("color", "#083d3b");

        Button btnImprimir = new Button("Imprimir reporte", VaadinIcon.PRINT.create(),
                e -> UI.getCurrent().getPage().executeJs("window.print()"));
        btnImprimir.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        btnImprimir.getStyle().set("background-color", "#083d3b");
        Button btnNuevo = new Button("Abrir nuevo turno", VaadinIcon.UNLOCK.create(),
                e -> UI.getCurrent().navigate(CajaView.class));

        add(titulo, construirReporte(reporte), new HorizontalLayout(btnImprimir, btnNuevo));
    }

    // Bloque del reporte: se usa antes del cierre (resumen) y después (reporte final)
    private Component construirReporte(ReporteTurno r) {
        VerticalLayout bloque = new VerticalLayout();
        bloque.addClassName("area-impresion");
        bloque.setPadding(true);
        bloque.setSpacing(false);
        bloque.getStyle()
                .set("border", "1px solid #b0bec5")
                .set("border-radius", "6px")
                .set("background-color", "#ffffff")
                .set("max-width", "480px");

        boolean cerrado = r.cierre() != null;

        bloque.add(centrado(r.negocio(), true));
        if (r.rfc() != null && !r.rfc().isBlank()) {
            bloque.add(centrado("RFC: " + r.rfc(), false));
        }
        if (r.direccionNegocio() != null && !r.direccionNegocio().isBlank()) {
            bloque.add(centrado(r.direccionNegocio(), false));
        }
        bloque.add(centrado(cerrado ? "CORTE DE CAJA (REPORTE DE TURNO)" : "RESUMEN DEL TURNO EN CURSO", true));
        bloque.add(separador());

        bloque.add(fila("Turno:", "#" + r.idTurno(), false));
        bloque.add(fila("Cajero:", r.cajero(), false));
        bloque.add(fila("Apertura:", r.apertura().format(Formato.FECHA_HORA), false));
        if (cerrado) {
            bloque.add(fila("Cierre:", r.cierre().format(Formato.FECHA_HORA), false));
        }
        bloque.add(separador());

        bloque.add(fila("Fondo inicial:", Formato.moneda(r.fondoInicial()), false));
        bloque.add(fila("Ventas en efectivo:", Formato.moneda(r.ventasEfectivo()), false));
        bloque.add(fila("Ventas con tarjeta:", Formato.moneda(r.ventasTarjeta()), false));
        bloque.add(fila("Ventas por transferencia:", Formato.moneda(r.ventasTransferencia()), false));
        bloque.add(fila("Total de ventas cobradas (" + r.numeroVentas() + "):", Formato.moneda(r.totalVentas()), true));
        bloque.add(fila("Retiros / devoluciones:", Formato.moneda(r.retirosDevoluciones()), false));
        bloque.add(separador());
        bloque.add(fila("Efectivo esperado en caja:", Formato.moneda(r.efectivoEsperado()), true));
        if (cerrado) {
            if (r.efectivoContado() != null) {
                bloque.add(fila("Efectivo contado:", Formato.moneda(r.efectivoContado()), false));
                BigDecimal d = r.diferencia();
                String texto = d.signum() == 0 ? "Sin diferencia"
                        : (d.signum() > 0 ? "Sobrante " : "Faltante ") + Formato.moneda(d.abs());
                bloque.add(fila("Diferencia:", texto, true));
            } else {
                bloque.add(fila("Efectivo contado:", "No capturado", false));
            }
        }
        return bloque;
    }

    private Component centrado(String texto, boolean negrita) {
        Div div = new Div();
        div.setText(texto);
        div.getStyle().set("text-align", "center").set("width", "100%");
        if (negrita) {
            div.getStyle().set("font-weight", "700");
        }
        return div;
    }

    private Component separador() {
        Hr hr = new Hr();
        hr.getStyle().set("border-top", "1px dashed #607d8b").set("width", "100%").set("margin", "8px 0");
        return hr;
    }

    private HorizontalLayout fila(String etiqueta, String valor, boolean negrita) {
        HorizontalLayout fila = new HorizontalLayout(new Span(etiqueta), new Span(valor));
        fila.setWidthFull();
        fila.setPadding(false);
        fila.setSpacing(false);
        fila.setJustifyContentMode(JustifyContentMode.BETWEEN);
        if (negrita) {
            fila.getStyle().set("font-weight", "700");
        }
        return fila;
    }
}
