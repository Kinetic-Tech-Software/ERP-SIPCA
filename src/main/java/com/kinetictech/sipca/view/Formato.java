package com.kinetictech.sipca.view;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Formatos comunes de las pantallas de Caja (moneda, cantidades y fechas). */
final class Formato {

    static final DateTimeFormatter FECHA_HORA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");
    static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");

    private Formato() {
    }

    static String moneda(BigDecimal valor) {
        return String.format(Locale.US, "$ %,.2f", valor == null ? BigDecimal.ZERO : valor);
    }

    static String cantidad(BigDecimal valor) {
        return valor == null ? "0" : valor.stripTrailingZeros().toPlainString();
    }
}
