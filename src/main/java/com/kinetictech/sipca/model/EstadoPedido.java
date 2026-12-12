package com.kinetictech.sipca.model;

public enum EstadoPedido {
    PENDIENTE_COBRO("Pendiente de Cobro"),
    EN_COBRO("En proceso de cobro"),
    PAGADO("Pagado"),
    CANCELADO("Cancelado");

    private final String etiqueta;

    EstadoPedido(String etiqueta) {
        this.etiqueta = etiqueta;
    }

    public String getEtiqueta() {
        return etiqueta;
    }
}
