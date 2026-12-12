package com.kinetictech.sipca.model;

public enum FormatoReporte {
    PDF("PDF", "pdf", "application/pdf"),
    XLSX("Excel (XLSX)", "xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final String etiqueta;
    private final String extension;
    private final String contentType;

    FormatoReporte(String etiqueta, String extension, String contentType) {
        this.etiqueta = etiqueta;
        this.extension = extension;
        this.contentType = contentType;
    }

    public String getEtiqueta() {
        return etiqueta;
    }

    public String getExtension() {
        return extension;
    }

    public String getContentType() {
        return contentType;
    }
}
