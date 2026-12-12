package com.kinetictech.sipca.view;

import com.kinetictech.sipca.service.CobroService.LineaCobro;
import com.kinetictech.sipca.service.CobroService.PagoTicket;
import com.kinetictech.sipca.service.CobroService.TicketVenta;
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

/**
 * CU-15 paso 6: Nota / Ticket de compra con folio consecutivo, desglose, impuestos, método de pago
 * y cambio. Se imprime con el diálogo de impresión del navegador (formato angosto de 80 mm).
 */
public class TicketDialog extends Dialog {

    public TicketDialog(TicketVenta t) {
        this(t, "Cobro registrado · " + t.folio());
    }

    // CU-19: la misma nota en modo consulta (historial)
    public TicketDialog(TicketVenta t, String titulo) {
        setHeaderTitle(titulo);
        setWidth("400px");
        setCloseOnOutsideClick(false);

        VerticalLayout ticket = new VerticalLayout();
        ticket.addClassName("area-impresion");
        ticket.setPadding(false);
        ticket.setSpacing(false);
        ticket.setWidth("300px");
        ticket.getStyle()
                .set("font-family", "'Courier New', monospace")
                .set("font-size", "0.8rem")
                .set("margin", "0 auto");

        ticket.add(centrado(t.negocio(), true));
        if (t.rfc() != null && !t.rfc().isBlank()) {
            ticket.add(centrado("RFC: " + t.rfc(), false));
        }
        if (t.direccionNegocio() != null && !t.direccionNegocio().isBlank()) {
            ticket.add(centrado(t.direccionNegocio(), false));
        }
        ticket.add(separador());
        ticket.add(fila("Ticket:", t.folio(), true));
        ticket.add(fila("Pedido:", t.folioPedido(), false));
        ticket.add(fila("Fecha:", t.fecha().format(Formato.FECHA_HORA), false));
        ticket.add(fila("Cajero:", t.cajero(), false));
        ticket.add(fila("Cliente:", t.cliente() != null ? t.cliente() : "Público en general", false));
        ticket.add(separador());

        for (LineaCobro l : t.lineas()) {
            ticket.add(texto(Formato.cantidad(l.cantidad()) + " x " + l.nombre()));
            ticket.add(fila("   @ " + Formato.moneda(l.precioUnitario()), Formato.moneda(l.subtotal()), false));
        }
        ticket.add(separador());
        ticket.add(fila("Subtotal:", Formato.moneda(t.subtotal()), false));
        ticket.add(fila("Impuestos:", Formato.moneda(t.impuestos()), false));
        ticket.add(fila("TOTAL:", Formato.moneda(t.total()), true));
        ticket.add(separador());
        for (PagoTicket p : t.pagos()) {
            ticket.add(fila(p.metodo().getEtiqueta() + ":", Formato.moneda(p.montoRecibido()), false));
        }
        ticket.add(fila("Recibido:", Formato.moneda(t.montoRecibido()), false));
        ticket.add(fila("Cambio:", Formato.moneda(t.cambio()), true));
        ticket.add(separador());
        ticket.add(centrado("¡Gracias por su compra!", false));

        add(ticket);

        Button btnImprimir = new Button("Imprimir", VaadinIcon.PRINT.create(),
                e -> UI.getCurrent().getPage().executeJs("window.print()"));
        btnImprimir.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        Button btnCerrar = new Button("Cerrar", e -> close());
        getFooter().add(btnCerrar, btnImprimir);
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

    private Component texto(String texto) {
        Div div = new Div();
        div.setText(texto);
        return div;
    }

    private Component separador() {
        Hr hr = new Hr();
        hr.getStyle().set("border-top", "1px dashed #000").set("width", "100%").set("margin", "6px 0");
        return hr;
    }

    private HorizontalLayout fila(String etiqueta, String valor, boolean negrita) {
        Span izquierda = new Span(etiqueta);
        Span derecha = new Span(valor);
        HorizontalLayout fila = new HorizontalLayout(izquierda, derecha);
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
