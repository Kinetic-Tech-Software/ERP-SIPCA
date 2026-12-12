package com.kinetictech.sipca.service;

import com.kinetictech.sipca.model.MetodoPago;
import com.kinetictech.sipca.model.TipoReporte;
import com.kinetictech.sipca.service.ReporteFinancieroService.DatosReporte;
import com.kinetictech.sipca.service.ReporteFinancieroService.FilaCorte;
import com.kinetictech.sipca.service.ReporteFinancieroService.FilaVenta;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.springframework.stereotype.Component;

/**
 * CU-20: construye el archivo del reporte financiero en XLSX o PDF.
 *
 * <p>Sin librerías externas (solo JDK 21): el XLSX se arma como SpreadsheetML dentro de un ZIP y el PDF
 * se escribe directamente con la fuente estándar Helvetica. Así no depende de Apache POI ni de OpenPDF.
 */
@Component
public class ReporteExportador {

    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter FECHA_HORA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");
    private static final Charset WIN_1252 = Charset.forName("windows-1252");

    // ------------------------------------------------------------------
    // XLSX
    // ------------------------------------------------------------------

    public byte[] xlsx(DatosReporte d) throws IOException {
        boolean ventas = d.tipo() == TipoReporte.VENTAS_CONSOLIDADAS;
        Hoja h = new Hoja();

        h.linea(d.negocio(), Hoja.TITULO);
        if (hayTexto(d.rfc())) {
            h.linea("RFC: " + d.rfc(), Hoja.NORMAL);
        }
        if (hayTexto(d.direccion())) {
            h.linea(d.direccion(), Hoja.NORMAL);
        }
        h.linea("REPORTE FINANCIERO · " + d.tipo().getEtiqueta().toUpperCase(Locale.ROOT), Hoja.NEGRITA);
        h.linea("Periodo consultado: " + d.desde().format(FECHA) + " al " + d.hasta().format(FECHA), Hoja.NORMAL);
        h.linea("Filtros: " + filtros(d), Hoja.NORMAL);
        h.linea("Emitido: " + d.emision().format(FECHA_HORA) + " por " + d.emitidoPor(), Hoja.NORMAL);
        h.saltar();

        if (ventas) {
            h.encabezados("Ticket", "Pedido", "Fecha y hora", "Cajero", "Método de pago", "Total");
            for (FilaVenta v : d.ventas()) {
                h.nueva();
                h.t(0, v.folioTicket(), Hoja.NORMAL);
                h.t(1, v.folioPedido(), Hoja.NORMAL);
                h.t(2, fechaHora(v.fecha()), Hoja.NORMAL);
                h.t(3, v.cajero(), Hoja.NORMAL);
                h.t(4, v.metodos(), Hoja.NORMAL);
                h.n(5, v.total(), Hoja.MONEDA);
                h.fin();
            }
        } else {
            h.encabezados("Turno", "Cajero", "Apertura", "Cierre", "Efectivo", "Tarjeta", "Transferencia",
                    "Total ventas", "Efectivo esperado", "Efectivo contado", "Diferencia");
            for (FilaCorte c : d.cortes()) {
                h.nueva();
                h.t(0, "#" + c.idTurno(), Hoja.NORMAL);
                h.t(1, c.cajero(), Hoja.NORMAL);
                h.t(2, fechaHora(c.apertura()), Hoja.NORMAL);
                h.t(3, fechaHora(c.cierre()), Hoja.NORMAL);
                h.n(4, c.efectivo(), Hoja.MONEDA);
                h.n(5, c.tarjeta(), Hoja.MONEDA);
                h.n(6, c.transferencia(), Hoja.MONEDA);
                h.n(7, c.totalVentas(), Hoja.MONEDA);
                h.n(8, c.efectivoEsperado(), Hoja.MONEDA);
                if (c.efectivoContado() != null) {
                    h.n(9, c.efectivoContado(), Hoja.MONEDA);
                } else {
                    h.t(9, "No capturado", Hoja.NORMAL);
                }
                if (c.diferencia() != null) {
                    h.n(10, c.diferencia(), Hoja.MONEDA);
                } else {
                    h.t(10, "-", Hoja.NORMAL);
                }
                h.fin();
            }
        }

        // Totales generales y subtotales por método de pago
        h.saltar();
        h.total("Subtotal efectivo", d.porMetodo().get(MetodoPago.EFECTIVO), Hoja.MONEDA);
        h.total("Subtotal tarjeta", d.porMetodo().get(MetodoPago.TARJETA), Hoja.MONEDA);
        h.total("Subtotal transferencia", d.porMetodo().get(MetodoPago.TRANSFERENCIA), Hoja.MONEDA);
        h.total("TOTAL GENERAL (" + d.registros() + " registros)", d.totalGeneral(), Hoja.MONEDA_NEGRITA);

        int columnas = ventas ? 6 : 11;
        StringBuilder cols = new StringBuilder("<cols>");
        for (int c = 0; c < columnas; c++) {
            int ancho = ((c == 1 && !ventas) || (c == 3 && ventas)) ? 30 : 20;
            cols.append("<col min=\"").append(c + 1).append("\" max=\"").append(c + 1)
                    .append("\" width=\"").append(ancho).append("\" customWidth=\"1\"/>");
        }
        cols.append("</cols>");

        String hojaXml = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
                + cols + "<sheetData>" + h.xml + "</sheetData></worksheet>";

        ByteArrayOutputStream salida = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(salida)) {
            entrada(zip, "[Content_Types].xml", CONTENT_TYPES);
            entrada(zip, "_rels/.rels", RELS);
            entrada(zip, "xl/workbook.xml", libro(d.tipo().getEtiqueta()));
            entrada(zip, "xl/_rels/workbook.xml.rels", LIBRO_RELS);
            entrada(zip, "xl/styles.xml", ESTILOS);
            entrada(zip, "xl/worksheets/sheet1.xml", hojaXml);
        }
        return salida.toByteArray();
    }

    private static void entrada(ZipOutputStream zip, String nombre, String contenido) throws IOException {
        zip.putNextEntry(new ZipEntry(nombre));
        zip.write(contenido.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static String libro(String nombreHoja) {
        String limpio = nombreHoja.replaceAll("[\\\\/?*\\[\\]:]", " ").trim();
        if (limpio.isEmpty()) {
            limpio = "Reporte";
        }
        if (limpio.length() > 31) {
            limpio = limpio.substring(0, 31);
        }
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\""
                + " xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">"
                + "<sheets><sheet name=\"" + xml(limpio) + "\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>";
    }

    private static final String CONTENT_TYPES = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
            + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
            + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
            + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
            + "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>"
            + "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>"
            + "<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>"
            + "</Types>";

    private static final String RELS = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
            + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
            + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>"
            + "</Relationships>";

    private static final String LIBRO_RELS = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
            + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
            + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/>"
            + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>"
            + "</Relationships>";

    /** Estilos: 0 normal, 1 negrita, 2 título, 3 encabezado, 4 moneda, 5 moneda negrita. */
    private static final String ESTILOS = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
            + "<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
            + "<numFmts count=\"1\"><numFmt numFmtId=\"164\" formatCode=\"&quot;$&quot;#,##0.00\"/></numFmts>"
            + "<fonts count=\"3\">"
            + "<font><sz val=\"11\"/><name val=\"Calibri\"/></font>"
            + "<font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font>"
            + "<font><b/><sz val=\"14\"/><name val=\"Calibri\"/></font>"
            + "</fonts>"
            + "<fills count=\"3\">"
            + "<fill><patternFill patternType=\"none\"/></fill>"
            + "<fill><patternFill patternType=\"gray125\"/></fill>"
            + "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FFD9D9D9\"/><bgColor indexed=\"64\"/></patternFill></fill>"
            + "</fills>"
            + "<borders count=\"2\">"
            + "<border><left/><right/><top/><bottom/><diagonal/></border>"
            + "<border><left/><right/><top/><bottom style=\"thin\"><color auto=\"1\"/></bottom><diagonal/></border>"
            + "</borders>"
            + "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>"
            + "<cellXfs count=\"6\">"
            + "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>"
            + "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/>"
            + "<xf numFmtId=\"0\" fontId=\"2\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/>"
            + "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"2\" borderId=\"1\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\"/>"
            + "<xf numFmtId=\"164\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>"
            + "<xf numFmtId=\"164\" fontId=\"1\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\" applyFont=\"1\"/>"
            + "</cellXfs>"
            + "<cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles>"
            + "</styleSheet>";

    /** Acumula las filas de la hoja en SpreadsheetML. */
    private static final class Hoja {
        static final int NORMAL = 0;
        static final int NEGRITA = 1;
        static final int TITULO = 2;
        static final int ENCABEZADO = 3;
        static final int MONEDA = 4;
        static final int MONEDA_NEGRITA = 5;

        final StringBuilder xml = new StringBuilder();
        int fila;

        void nueva() {
            fila++;
            xml.append("<row r=\"").append(fila).append("\">");
        }

        void fin() {
            xml.append("</row>");
        }

        void saltar() {
            fila++;
        }

        void t(int col, String texto, int estilo) {
            xml.append("<c r=\"").append(ref(col)).append("\" s=\"").append(estilo)
                    .append("\" t=\"inlineStr\"><is><t xml:space=\"preserve\">")
                    .append(ReporteExportador.xml(texto)).append("</t></is></c>");
        }

        void n(int col, BigDecimal valor, int estilo) {
            BigDecimal v = valor == null ? BigDecimal.ZERO : valor;
            xml.append("<c r=\"").append(ref(col)).append("\" s=\"").append(estilo).append("\"><v>")
                    .append(v.toPlainString()).append("</v></c>");
        }

        void linea(String texto, int estilo) {
            nueva();
            t(0, texto, estilo);
            fin();
        }

        void encabezados(String... titulos) {
            nueva();
            for (int i = 0; i < titulos.length; i++) {
                t(i, titulos[i], ENCABEZADO);
            }
            fin();
        }

        void total(String etiqueta, BigDecimal valor, int estiloValor) {
            nueva();
            t(0, etiqueta, NEGRITA);
            n(1, valor, estiloValor);
            fin();
        }

        private String ref(int col) {
            return String.valueOf((char) ('A' + col)) + fila;
        }
    }

    private static String xml(String texto) {
        if (texto == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(texto.length() + 16);
        for (int i = 0; i < texto.length(); i++) {
            char c = texto.charAt(i);
            switch (c) {
                case '&' -> sb.append("&amp;");
                case '<' -> sb.append("&lt;");
                case '>' -> sb.append("&gt;");
                case '"' -> sb.append("&quot;");
                default -> {
                    if (c >= 0x20 || c == '\t' || c == '\n' || c == '\r') {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------
    // PDF
    // ------------------------------------------------------------------

    public byte[] pdf(DatosReporte d) throws IOException {
        Pdf p = new Pdf();

        p.centrado(d.negocio(), 15, true);
        if (hayTexto(d.rfc())) {
            p.centrado("RFC: " + d.rfc(), 9, false);
        }
        if (hayTexto(d.direccion())) {
            p.centrado(d.direccion(), 9, false);
        }
        p.centrado("REPORTE FINANCIERO · " + d.tipo().getEtiqueta().toUpperCase(Locale.ROOT), 11, true);
        p.espacio(8);
        p.linea("Periodo consultado: " + d.desde().format(FECHA) + " al " + d.hasta().format(FECHA), 9, false);
        p.linea("Filtros: " + filtros(d), 9, false);
        p.linea("Emitido: " + d.emision().format(FECHA_HORA) + " por " + d.emitidoPor(), 9, false);
        p.espacio(8);

        List<String[]> filas = new ArrayList<>();
        if (d.tipo() == TipoReporte.VENTAS_CONSOLIDADAS) {
            for (FilaVenta v : d.ventas()) {
                filas.add(new String[] {v.folioTicket(), v.folioPedido(), fechaHora(v.fecha()), v.cajero(),
                        v.metodos(), dinero(v.total())});
            }
            p.tabla(new String[] {"Ticket", "Pedido", "Fecha y hora", "Cajero", "Método de pago", "Total"},
                    new float[] {1.2f, 1.2f, 2f, 3f, 2.4f, 1.6f},
                    new boolean[] {false, false, false, false, false, true}, filas, 9);
        } else {
            for (FilaCorte c : d.cortes()) {
                filas.add(new String[] {"#" + c.idTurno(), c.cajero(), fechaHora(c.apertura()), fechaHora(c.cierre()),
                        dinero(c.efectivo()), dinero(c.tarjeta()), dinero(c.transferencia()), dinero(c.totalVentas()),
                        dinero(c.efectivoEsperado()),
                        c.efectivoContado() != null ? dinero(c.efectivoContado()) : "No capturado",
                        c.diferencia() != null ? dinero(c.diferencia()) : "-"});
            }
            p.tabla(new String[] {"Turno", "Cajero", "Apertura", "Cierre", "Efectivo", "Tarjeta", "Transf.",
                            "Total ventas", "Esperado", "Contado", "Diferencia"},
                    new float[] {0.8f, 2.2f, 1.9f, 1.9f, 1.4f, 1.4f, 1.5f, 1.5f, 1.6f, 1.6f, 1.5f},
                    new boolean[] {false, false, false, false, true, true, true, true, true, true, true}, filas, 8);
        }

        p.espacio(8);
        p.totales(new String[][] {
                {"Subtotal efectivo", dinero(d.porMetodo().get(MetodoPago.EFECTIVO))},
                {"Subtotal tarjeta", dinero(d.porMetodo().get(MetodoPago.TARJETA))},
                {"Subtotal transferencia", dinero(d.porMetodo().get(MetodoPago.TRANSFERENCIA))},
                {"TOTAL GENERAL (" + d.registros() + " registros)", dinero(d.totalGeneral())}});
        return p.bytes();
    }

    /** Escritor mínimo de PDF: A4 horizontal, Helvetica, tablas con cuadrícula y salto de página. */
    private static final class Pdf {
        static final float W = 842f;
        static final float H = 595f;
        static final float M = 28f;
        static final float BASE = 40f;

        // Anchos de Helvetica (1/1000 em) para ASCII 32..126
        private static final int[] ANCHOS = {
                278, 278, 355, 556, 556, 889, 667, 191, 333, 333, 389, 584, 278, 333, 278, 278,
                556, 556, 556, 556, 556, 556, 556, 556, 556, 556, 278, 278, 584, 584, 584, 556,
                1015, 667, 667, 722, 722, 667, 611, 778, 722, 278, 500, 667, 556, 833, 722, 778,
                667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 278, 278, 278, 469, 556,
                333, 556, 556, 500, 556, 556, 278, 556, 556, 222, 222, 500, 222, 833, 556, 556,
                556, 556, 333, 500, 278, 556, 500, 722, 500, 500, 500, 334, 260, 334, 584};

        private final List<StringBuilder> paginas = new ArrayList<>();
        private StringBuilder pag;
        private float y;

        Pdf() {
            nuevaPagina();
        }

        void nuevaPagina() {
            pag = new StringBuilder();
            paginas.add(pag);
            y = H - M;
        }

        void espacio(float alto) {
            y -= alto;
        }

        void centrado(String texto, float size, boolean negrita) {
            for (String l : envolver(texto, W - 2 * M, size, negrita)) {
                y -= size * 1.25f;
                texto((W - ancho(l, size, negrita)) / 2, y, l, size, negrita);
                y -= size * 0.15f;
            }
        }

        void linea(String texto, float size, boolean negrita) {
            for (String l : envolver(texto, W - 2 * M, size, negrita)) {
                comprobarEspacio(size * 1.4f);
                y -= size * 1.25f;
                texto(M, y, l, size, negrita);
                y -= size * 0.15f;
            }
        }

        void tabla(String[] enc, float[] pesos, boolean[] derecha, List<String[]> datos, float size) {
            float util = W - 2 * M;
            float suma = 0;
            for (float p : pesos) {
                suma += p;
            }
            float[] w = new float[pesos.length];
            float[] x = new float[pesos.length];
            float cx = M;
            for (int i = 0; i < pesos.length; i++) {
                w[i] = util * pesos[i] / suma;
                x[i] = cx;
                cx += w[i];
            }
            fila(enc, x, w, derecha, size, true);
            for (String[] f : datos) {
                if (y - alto(f, w, size, false) < BASE) {
                    nuevaPagina();
                    fila(enc, x, w, derecha, size, true);
                }
                fila(f, x, w, derecha, size, false);
            }
        }

        void totales(String[][] filas) {
            float size = 9;
            float alto = size * 1.2f + 6;
            if (y - alto * filas.length < BASE) {
                nuevaPagina();
            }
            float ancho = (W - 2 * M) * 0.4f;
            float x0 = W - M - ancho;
            for (int i = 0; i < filas.length; i++) {
                boolean ultima = i == filas.length - 1;
                y -= alto;
                texto(x0, y + 4, filas[i][0], size, ultima);
                texto(x0 + ancho - ancho(filas[i][1], size, ultima), y + 4, filas[i][1], size, ultima);
            }
        }

        private void comprobarEspacio(float alto) {
            if (y - alto < BASE) {
                nuevaPagina();
            }
        }

        private float alto(String[] celdas, float[] w, float size, boolean negrita) {
            int max = 1;
            for (int i = 0; i < celdas.length; i++) {
                max = Math.max(max, envolver(celdas[i], w[i] - 6, size, negrita).size());
            }
            return max * size * 1.2f + 6;
        }

        private void fila(String[] celdas, float[] x, float[] w, boolean[] derecha, float size, boolean encabezado) {
            float alto = alto(celdas, w, size, encabezado);
            float abajo = y - alto;
            for (int i = 0; i < celdas.length; i++) {
                if (encabezado) {
                    pag.append("0.88 g ").append(n(x[i])).append(' ').append(n(abajo)).append(' ')
                            .append(n(w[i])).append(' ').append(n(alto)).append(" re f 0 g\n");
                }
                pag.append("0.5 w 0.6 G ").append(n(x[i])).append(' ').append(n(abajo)).append(' ')
                        .append(n(w[i])).append(' ').append(n(alto)).append(" re S\n");
                List<String> lineas = envolver(celdas[i], w[i] - 6, size, encabezado);
                for (int k = 0; k < lineas.size(); k++) {
                    String l = lineas.get(k);
                    float tx = derecha[i] ? x[i] + w[i] - 3 - ancho(l, size, encabezado) : x[i] + 3;
                    texto(tx, y - 3 - size * 0.85f - k * size * 1.2f, l, size, encabezado);
                }
            }
            y = abajo;
        }

        private void texto(float x, float yBase, String t, float size, boolean negrita) {
            pag.append("BT /").append(negrita ? "F2" : "F1").append(' ').append(n(size)).append(" Tf ")
                    .append(n(x)).append(' ').append(n(yBase)).append(" Td (").append(escapar(t)).append(") Tj ET\n");
        }

        float ancho(String t, float size, boolean negrita) {
            float total = 0;
            for (int i = 0; i < t.length(); i++) {
                char c = t.charAt(i);
                total += (c >= 32 && c <= 126) ? ANCHOS[c - 32] : 556;
            }
            return total * size / 1000f * (negrita ? 1.06f : 1f);
        }

        List<String> envolver(String texto, float limite, float size, boolean negrita) {
            List<String> lineas = new ArrayList<>();
            String t = texto == null ? "" : texto.replace('\r', ' ').replace('\n', ' ').trim();
            StringBuilder actual = new StringBuilder();
            for (String palabra : t.split("\\s+")) {
                if (palabra.isEmpty()) {
                    continue;
                }
                // Parte las palabras más largas que la celda
                while (ancho(palabra, size, negrita) > limite && palabra.length() > 1) {
                    int corte = palabra.length() - 1;
                    while (corte > 1 && ancho(palabra.substring(0, corte), size, negrita) > limite) {
                        corte--;
                    }
                    if (actual.length() > 0) {
                        lineas.add(actual.toString());
                        actual.setLength(0);
                    }
                    lineas.add(palabra.substring(0, corte));
                    palabra = palabra.substring(corte);
                }
                String prueba = actual.length() == 0 ? palabra : actual + " " + palabra;
                if (actual.length() > 0 && ancho(prueba, size, negrita) > limite) {
                    lineas.add(actual.toString());
                    actual.setLength(0);
                    actual.append(palabra);
                } else {
                    actual.setLength(0);
                    actual.append(prueba);
                }
            }
            if (actual.length() > 0 || lineas.isEmpty()) {
                lineas.add(actual.toString());
            }
            return lineas;
        }

        private static String escapar(String t) {
            CharsetEncoder enc = WIN_1252.newEncoder();
            StringBuilder sb = new StringBuilder(t.length() + 8);
            for (int i = 0; i < t.length(); i++) {
                char c = t.charAt(i);
                if (c == '\\' || c == '(' || c == ')') {
                    sb.append('\\').append(c);
                } else if (c < 32) {
                    sb.append(' ');
                } else if (enc.canEncode(c)) {
                    sb.append(c);
                } else {
                    sb.append('?');
                }
            }
            return sb.toString();
        }

        private static String n(float v) {
            return String.format(Locale.US, "%.2f", v);
        }

        byte[] bytes() throws IOException {
            int total = paginas.size();
            for (int i = 0; i < total; i++) {
                y = 16;
                pag = paginas.get(i);
                String pie = "Página " + (i + 1) + " de " + total;
                texto((W - ancho(pie, 8, false)) / 2, y, pie, 8, false);
            }

            int objetos = 4 + 2 * total;
            int[] offsets = new int[objetos + 1];
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            out.write(new byte[] {'%', 'P', 'D', 'F', '-', '1', '.', '4', '\n', '%', (byte) 0xE2, (byte) 0xE3,
                    (byte) 0xCF, (byte) 0xD3, '\n'});

            objeto(out, offsets, 1, "<< /Type /Catalog /Pages 2 0 R >>");
            StringBuilder kids = new StringBuilder();
            for (int i = 0; i < total; i++) {
                kids.append(5 + 2 * i).append(" 0 R ");
            }
            objeto(out, offsets, 2, "<< /Type /Pages /Kids [" + kids + "] /Count " + total + " >>");
            objeto(out, offsets, 3,
                    "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>");
            objeto(out, offsets, 4,
                    "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>");
            for (int i = 0; i < total; i++) {
                int pagina = 5 + 2 * i;
                int contenido = pagina + 1;
                objeto(out, offsets, pagina, "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 " + (int) W + " " + (int) H
                        + "] /Resources << /Font << /F1 3 0 R /F2 4 0 R >> >> /Contents " + contenido + " 0 R >>");
                byte[] datos = paginas.get(i).toString().getBytes(WIN_1252);
                offsets[contenido] = out.size();
                out.write((contenido + " 0 obj\n<< /Length " + datos.length + " >>\nstream\n")
                        .getBytes(StandardCharsets.ISO_8859_1));
                out.write(datos);
                out.write("\nendstream\nendobj\n".getBytes(StandardCharsets.ISO_8859_1));
            }

            int xref = out.size();
            StringBuilder tabla = new StringBuilder("xref\n0 " + (objetos + 1) + "\n0000000000 65535 f \n");
            for (int i = 1; i <= objetos; i++) {
                tabla.append(String.format(Locale.US, "%010d 00000 n \n", offsets[i]));
            }
            tabla.append("trailer\n<< /Size ").append(objetos + 1).append(" /Root 1 0 R >>\nstartxref\n")
                    .append(xref).append("\n%%EOF\n");
            out.write(tabla.toString().getBytes(StandardCharsets.ISO_8859_1));
            return out.toByteArray();
        }

        private static void objeto(ByteArrayOutputStream out, int[] offsets, int numero, String cuerpo)
                throws IOException {
            offsets[numero] = out.size();
            out.write((numero + " 0 obj\n" + cuerpo + "\nendobj\n").getBytes(StandardCharsets.ISO_8859_1));
        }
    }

    // ------------------------------------------------------------------
    // Comunes
    // ------------------------------------------------------------------

    private String filtros(DatosReporte d) {
        return "Tipo: " + d.tipo().getEtiqueta() + " · Desde: " + d.desde().format(FECHA) + " · Hasta: "
                + d.hasta().format(FECHA) + " · Solo transacciones confirmadas";
    }

    private String fechaHora(LocalDateTime fecha) {
        return fecha == null ? "-" : fecha.format(FECHA_HORA);
    }

    private String dinero(BigDecimal valor) {
        return String.format(Locale.US, "$ %,.2f", valor == null ? BigDecimal.ZERO : valor);
    }

    private boolean hayTexto(String texto) {
        return texto != null && !texto.isBlank();
    }
}
