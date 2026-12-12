package com.kinetictech.sipca.model;

public enum Rol {
    ADMIN("Administrador"),
    VENDEDOR_VITRINA("Vendedor de Vitrina"),
    CAJERO("Cajero"),
    CONTADOR("Contador"),
    PRODUCCION("Personal de Producción");

    private final String etiqueta;

    Rol(String etiqueta) {
        this.etiqueta = etiqueta;
    }

    public String getEtiqueta() {
        return etiqueta;
    }
}