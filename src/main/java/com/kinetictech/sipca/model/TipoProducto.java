package com.kinetictech.sipca.model;

public enum TipoProducto {
    ALIMENTO("Alimento"),
    MEDICAMENTO("Medicamento");

    private final String etiqueta;

    TipoProducto(String etiqueta) {
        this.etiqueta = etiqueta;
    }

    public String getEtiqueta() {
        return etiqueta;
    }
}