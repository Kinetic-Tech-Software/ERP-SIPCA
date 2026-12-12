package com.kinetictech.sipca.model;

public enum TipoReporte {
    VENTAS_CONSOLIDADAS("Ventas consolidadas"),
    CORTES_CAJA("Cortes de caja");

    private final String etiqueta;

    TipoReporte(String etiqueta) {
        this.etiqueta = etiqueta;
    }

    public String getEtiqueta() {
        return etiqueta;
    }
}
