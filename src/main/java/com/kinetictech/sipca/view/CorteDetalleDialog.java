package com.kinetictech.sipca.view;

import com.kinetictech.sipca.service.CorteCajaService.ReporteTurno;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Hr;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.orderedlayout.FlexComponent.JustifyContentMode;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import java.math.BigDecimal;

/** CU-19 paso 6: desglose de un corte de caja ya cerrado, en vista de solo lectura. */
public class CorteDetalleDialog extends Dialog {

    public CorteDetalleDialog(ReporteTurno r) {
        setHeaderTitle("Corte de caja · Turno #" + r.idTurno());
        setWidth("480px");
        setCloseOnOutsideClick(false);

        VerticalLayout bloque = new VerticalLayout();
        bloque.addClassName("area-impresion");
        bloque.setPadding(true);
        bloque.setSpacing(false);

        bloque.add(centrado(r.negocio(), true));
        if (r.rfc() != null && !r.rfc().isBlank()) {
            bloque.add(centrado("RFC: " + r.rfc(), false));
        }
        if (r.direccionNegocio() != null && !r.direccionNegocio().isBlank()) {
            bloque.add(centrado(r.direccionNegocio(), false));
        }
        bloque.add(centrado("CORTE DE CAJA (REPORTE DE TURNO)", true));
        bloque.add(separador());
        bloque.add(fila("Turno:", "#" + r.idTurno(), false));
        bloque.add(fila("Cajero:", r.cajero(), false));
        bloque.add(fila("Apertura:", r.apertura().format(Formato.FECHA_HORA), false));
        if (r.cierre() != null) {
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
        if (r.efectivoContado() != null) {
            bloque.add(fila("Efectivo contado:", Formato.moneda(r.efectivoContado()), false));
            BigDecimal d = r.diferencia() != null ? r.diferencia() : BigDecimal.ZERO;
            String texto = d.signum() == 0 ? "Sin diferencia"
                    : (d.signum() > 0 ? "Sobrante " : "Faltante ") + Formato.moneda(d.abs());
            bloque.add(fila("Diferencia:", texto, true));
        } else {
            bloque.add(fila("Efectivo contado:", "No capturado", false));
        }
        add(bloque);

        Button btnImprimir = new Button("Imprimir", VaadinIcon.PRINT.create(),
                e -> UI.getCurrent().getPage().executeJs("window.print()"));
        btnImprimir.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        getFooter().add(new Button("Cerrar", e -> close()), btnImprimir);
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
