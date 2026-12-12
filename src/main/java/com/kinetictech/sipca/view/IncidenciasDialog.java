package com.kinetictech.sipca.view;

import com.kinetictech.sipca.service.ProduccionService;
import com.kinetictech.sipca.service.ProduccionService.IncidenciaAbierta;
import com.kinetictech.sipca.session.SesionHelper;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.grid.GridVariant;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import java.util.List;

/**
 * CU-18 FA-001: incidencias que Producción reportó y que Administración y Vitrina deben atender
 * (por ejemplo, avisar al cliente o reponer mercancía).
 */
public class IncidenciasDialog extends Dialog {

    private final ProduccionService produccionService;
    private final Runnable alCambiar;
    private final Grid<IncidenciaAbierta> tabla = new Grid<>();
    private final Span vacio = new Span("No hay incidencias de producción pendientes.");

    public IncidenciasDialog(ProduccionService produccionService, Runnable alCambiar) {
        this.produccionService = produccionService;
        this.alCambiar = alCambiar;

        setHeaderTitle("Incidencias de Producción");
        setWidth("860px");
        setCloseOnOutsideClick(false);

        tabla.addThemeVariants(GridVariant.LUMO_ROW_STRIPES);
        tabla.setHeight("340px");
        tabla.addColumn(IncidenciaAbierta::folioVenta).setHeader("Pedido").setAutoWidth(true).setFlexGrow(0);
        tabla.addColumn(IncidenciaAbierta::producto).setHeader("Productos").setAutoWidth(true);
        tabla.addColumn(IncidenciaAbierta::motivo).setHeader("Motivo").setFlexGrow(2);
        tabla.addColumn(IncidenciaAbierta::reportadoPor).setHeader("Reportó").setAutoWidth(true);
        tabla.addColumn(i -> i.fecha().format(Formato.FECHA_HORA)).setHeader("Fecha").setAutoWidth(true).setFlexGrow(0);
        tabla.addComponentColumn(i -> {
            Button atender = new Button("Marcar atendida", VaadinIcon.CHECK.create(), e -> atender(i));
            atender.addThemeVariants(ButtonVariant.LUMO_SUCCESS, ButtonVariant.LUMO_SMALL);
            return atender;
        }).setHeader("").setAutoWidth(true).setFlexGrow(0);

        vacio.getStyle().set("color", "#5f6b73");
        add(new VerticalLayout(vacio, tabla));
        getFooter().add(new Button("Cerrar", e -> close()));
        cargar();
    }

    private void cargar() {
        List<IncidenciaAbierta> abiertas;
        try {
            abiertas = produccionService.listarIncidenciasAbiertas(SesionHelper.obtenerNombreUsuarioActual());
        } catch (IllegalArgumentException ex) {
            Notification.show(ex.getMessage(), 4000, Notification.Position.TOP_END)
                    .addThemeVariants(NotificationVariant.LUMO_ERROR);
            close();
            return;
        }
        tabla.setItems(abiertas);
        tabla.setVisible(!abiertas.isEmpty());
        vacio.setVisible(abiertas.isEmpty());
    }

    private void atender(IncidenciaAbierta i) {
        try {
            produccionService.atenderIncidencia(i.id(), SesionHelper.obtenerNombreUsuarioActual());
        } catch (RuntimeException ex) {
            Notification.show(ex.getMessage(), 4000, Notification.Position.TOP_END)
                    .addThemeVariants(NotificationVariant.LUMO_ERROR);
            return;
        }
        cargar();
        alCambiar.run();
    }
}
