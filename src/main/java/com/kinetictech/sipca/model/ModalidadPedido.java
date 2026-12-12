package com.kinetictech.sipca.model;

public enum ModalidadPedido {
    MOSTRADOR("Mostrador"),
    ENVIO("Envío a domicilio"),
    PREPARACION_MEDICAMENTO("Preparación de medicamento");

    private final String etiqueta;

    ModalidadPedido(String etiqueta) {
        this.etiqueta = etiqueta;
    }

    public String getEtiqueta() {
        return etiqueta;
    }
}
