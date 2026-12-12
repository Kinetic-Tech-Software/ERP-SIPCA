package com.kinetictech.sipca.view;

import com.kinetictech.sipca.model.Rol;
import com.kinetictech.sipca.service.TurnoCajaService;
import com.kinetictech.sipca.service.TurnoCajaService.FondoInvalidoException;
import com.kinetictech.sipca.service.TurnoCajaService.TurnoActivoException;
import com.kinetictech.sipca.service.TurnoCajaService.TurnoInfo;
import com.kinetictech.sipca.session.SesionHelper;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.BigDecimalField;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.BeforeEnterObserver;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import java.math.BigDecimal;
import java.util.Optional;

/**
 * MO_03 - Caja y Finanzas. CU-13: Abrir Turno de Caja.
 * Si el cajero ya tiene un turno abierto (FA-002) se le notifica y se le redirige a la
 * bandeja de pedidos pendientes por cobrar (CU-14).
 */
@Route(value = "caja", layout = MainLayout.class)
@PageTitle("Abrir Turno de Caja | ERP SIPCA")
public class CajaView extends VerticalLayout implements BeforeEnterObserver {

    private final TurnoCajaService turnoService;

    private final BigDecimalField txtFondo = new BigDecimalField("Fondo inicial en efectivo");
    private final Span alertaError = new Span();

    public CajaView(TurnoCajaService turnoService) {
        this.turnoService = turnoService;

        setPadding(true);
        setSpacing(true);
        setMaxWidth("520px");

        H2 titulo = new H2("Abrir Turno de Caja");
        titulo.getStyle().set("margin", "0").set("color", "#083d3b");

        Paragraph indicacion = new Paragraph(
                "Capture el monto en efectivo con el que inicia operaciones y confirme la apertura "
                        + "para habilitar la pantalla de cobros.");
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

        txtFondo.setRequiredIndicatorVisible(true);
        txtFondo.setPrefixComponent(new Span("$"));
        txtFondo.setValue(BigDecimal.ZERO);
        txtFondo.setWidthFull();
        txtFondo.setHelperText("Debe ser mayor o igual a $0.00");

        Button btnConfirmar = new Button("Confirmar Apertura", VaadinIcon.UNLOCK.create(), e -> confirmar());
        btnConfirmar.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        btnConfirmar.getStyle().set("background-color", "#083d3b");
        btnConfirmar.addClickShortcut(com.vaadin.flow.component.Key.ENTER);

        add(titulo, indicacion, alertaError, txtFondo, btnConfirmar);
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
        // CU-13 paso 2 / FA-002: ya existe un turno abierto, se redirige a la bandeja de cobros
        Optional<TurnoInfo> activo = turnoService.buscarTurnoActivo(SesionHelper.obtenerNombreUsuarioActual());
        if (activo.isPresent()) {
            notificarTurnoActivo();
            event.forwardTo(BandejaCobrosView.class);
        }
    }

    // CU-13 pasos 3 a 5
    private void confirmar() {
        alertaError.setVisible(false);
        txtFondo.setInvalid(false);
        try {
            TurnoInfo turno = turnoService.abrirTurno(txtFondo.getValue(), SesionHelper.obtenerNombreUsuarioActual());
            Notification ok = Notification.show(
                    "Turno #" + turno.id() + " abierto con fondo inicial de "
                            + String.format(java.util.Locale.US, "$ %,.2f", turno.fondoInicial()),
                    4000, Notification.Position.TOP_END);
            ok.addThemeVariants(NotificationVariant.LUMO_SUCCESS);
            UI.getCurrent().navigate(BandejaCobrosView.class);
        } catch (FondoInvalidoException ex) {
            // FA-001: el usuario corrige y vuelve a confirmar (paso 3)
            txtFondo.setInvalid(true);
            txtFondo.setErrorMessage(ex.getMessage());
            alertaError.setText(ex.getMessage());
            alertaError.setVisible(true);
        } catch (TurnoActivoException ex) {
            notificarTurnoActivo();
            UI.getCurrent().navigate(BandejaCobrosView.class);
        } catch (IllegalArgumentException ex) {
            alertaError.setText(ex.getMessage());
            alertaError.setVisible(true);
        }
    }

    private void notificarTurnoActivo() {
        Notification aviso = Notification.show(
                TurnoCajaService.MSG_TURNO_ACTIVO, 4000, Notification.Position.TOP_END);
        aviso.addThemeVariants(NotificationVariant.LUMO_PRIMARY);
    }
}
