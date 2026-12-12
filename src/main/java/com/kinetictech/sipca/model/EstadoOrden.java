package com.kinetictech.sipca.model;

public enum EstadoOrden {
    PENDIENTE("Pendiente"),
    EN_PREPARACION("En preparación"),
    LISTA("Lista"),
    ENTREGADA("Entregado"),
    CON_INCIDENCIA("Con incidencia");

    private final String etiqueta;

    EstadoOrden(String etiqueta) {
        this.etiqueta = etiqueta;
    }

    public String getEtiqueta() {
        return etiqueta;
    }
}
