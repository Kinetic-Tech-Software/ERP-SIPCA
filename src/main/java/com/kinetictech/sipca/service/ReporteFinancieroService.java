package com.kinetictech.sipca.service;

import com.kinetictech.sipca.model.BitacoraReporte;
import com.kinetictech.sipca.model.EstadoTurno;
import com.kinetictech.sipca.model.FormatoReporte;
import com.kinetictech.sipca.model.MetodoPago;
import com.kinetictech.sipca.model.Pago;
import com.kinetictech.sipca.model.Rol;
import com.kinetictech.sipca.model.Ticket;
import com.kinetictech.sipca.model.TipoReporte;
import com.kinetictech.sipca.model.TurnoCaja;
import com.kinetictech.sipca.model.Usuario;
import com.kinetictech.sipca.repository.BitacoraReporteRepository;
import com.kinetictech.sipca.repository.PagoRepository;
import com.kinetictech.sipca.repository.TicketRepository;
import com.kinetictech.sipca.repository.TurnoCajaRepository;
import com.kinetictech.sipca.repository.UsuarioRepository;
import jakarta.persistence.criteria.Predicate;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Módulo de Reportes - CU-20: Reporte Financiero (RF-14, RNF-09, RNF-10).
 * Solo lee transacciones confirmadas; lo único que escribe es la bitácora de auditoría de la
 * exportación, y solo cuando el archivo ya se construyó (FA-002: un fallo no toca la base de datos).
 */
@Service
public class ReporteFinancieroService {

    public static final String MSG_RANGO_INVALIDO = "La fecha inicial no puede ser mayor que la fecha final";
    public static final String MSG_FECHAS_OBLIGATORIAS = "Seleccione la fecha inicial y la fecha final del periodo";
    public static final String MSG_SIN_DATOS = "No hay transacciones confirmadas en el periodo seleccionado";
    public static final String MSG_ERROR_ARCHIVO = "No fue posible generar el archivo en este momento";

    private static final Logger LOG = LoggerFactory.getLogger(ReporteFinancieroService.class);
    private static final String MSG_SEGURIDAD = "No se puede realizar esta acción por seguridad";
    private static final int LOTE_IDS = 1000;
    private static final DateTimeFormatter NOMBRE_ARCHIVO = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final TicketRepository ticketRepository;
    private final TurnoCajaRepository turnoRepository;
    private final PagoRepository pagoRepository;
    private final UsuarioRepository usuarioRepository;
    private final BitacoraReporteRepository bitacoraRepository;
    private final ReporteExportador exportador;

    private final String negocioNombre;
    private final String negocioRfc;
    private final String negocioDireccion;

    public ReporteFinancieroService(
            TicketRepository ticketRepository,
            TurnoCajaRepository turnoRepository,
            PagoRepository pagoRepository,
            UsuarioRepository usuarioRepository,
            BitacoraReporteRepository bitacoraRepository,
            ReporteExportador exportador,
            @Value("${sipca.negocio.nombre:SIPCA}") String negocioNombre,
            @Value("${sipca.negocio.rfc:}") String negocioRfc,
            @Value("${sipca.negocio.direccion:Chilpancingo de los Bravo, Guerrero}") String negocioDireccion) {
        this.ticketRepository = ticketRepository;
        this.turnoRepository = turnoRepository;
        this.pagoRepository = pagoRepository;
        this.usuarioRepository = usuarioRepository;
        this.bitacoraRepository = bitacoraRepository;
        this.exportador = exportador;
        this.negocioNombre = negocioNombre;
        this.negocioRfc = negocioRfc;
        this.negocioDireccion = negocioDireccion;
    }

    // ------------------------------------------------------------------
    // Tipos de datos
    // ------------------------------------------------------------------

    public record FilaVenta(
            String folioTicket, String folioPedido, LocalDateTime fecha, String cajero, String metodos, BigDecimal total) {
    }

    public record FilaCorte(
            Long idTurno, String cajero, LocalDateTime apertura, LocalDateTime cierre, BigDecimal efectivo,
            BigDecimal tarjeta, BigDecimal transferencia, BigDecimal totalVentas, BigDecimal efectivoEsperado,
            BigDecimal efectivoContado, BigDecimal diferencia) {
    }

    /** Todo lo que lleva el archivo: encabezado institucional, periodo, filtros, emisión y totales. */
    public record DatosReporte(
            TipoReporte tipo, LocalDate desde, LocalDate hasta, LocalDateTime emision, String emitidoPor,
            String negocio, String rfc, String direccion, List<FilaVenta> ventas, List<FilaCorte> cortes,
            Map<MetodoPago, BigDecimal> porMetodo, BigDecimal totalGeneral, int registros) {
    }

    /** Archivo listo para descargar. */
    public record ArchivoReporte(String nombre, String contentType, byte[] contenido) {
    }

    /** Fechas inválidas o periodo sin transacciones (FA-001). */
    public static class ReporteInvalidoException extends IllegalArgumentException {
        public ReporteInvalidoException(String mensaje) {
            super(mensaje);
        }
    }

    /** Falló la construcción del archivo (FA-002); se puede reintentar. */
    public static class ExportacionFallidaException extends IllegalStateException {
        public ExportacionFallidaException(Throwable causa) {
            super(MSG_ERROR_ARCHIVO, causa);
        }
    }

    // ------------------------------------------------------------------
    // Pasos 4 y 5
    // ------------------------------------------------------------------

    @Transactional
    public ArchivoReporte generar(
            TipoReporte tipo, LocalDate desde, LocalDate hasta, FormatoReporte formato, String nombreUsuario) {
        Usuario usuario = obtenerAutorizado(nombreUsuario);
        if (tipo == null || formato == null || desde == null || hasta == null) {
            throw new ReporteInvalidoException(MSG_FECHAS_OBLIGATORIAS);
        }
        if (desde.isAfter(hasta)) {
            throw new ReporteInvalidoException(MSG_RANGO_INVALIDO);
        }

        // Paso 4: solo transacciones confirmadas, con totales y subtotales por método de pago
        LocalDateTime emision = LocalDateTime.now();
        DatosReporte datos = tipo == TipoReporte.VENTAS_CONSOLIDADAS
                ? consolidarVentas(desde, hasta, emision, usuario)
                : consolidarCortes(desde, hasta, emision, usuario);
        if (datos.registros() == 0) {
            throw new ReporteInvalidoException(MSG_SIN_DATOS);
        }

        // Paso 5: construye el archivo; cualquier fallo se captura sin tocar la base de datos
        byte[] contenido;
        try {
            contenido = formato == FormatoReporte.PDF ? exportador.pdf(datos) : exportador.xlsx(datos);
        } catch (Exception | LinkageError ex) {
            LOG.error("CU-20: error al generar el reporte {} en {}", tipo, formato, ex);
            throw new ExportacionFallidaException(ex);
        }

        // Se audita antes de iniciar la descarga (RNF-09)
        BitacoraReporte registro = new BitacoraReporte();
        registro.setUsuario(usuario);
        registro.setTipo(tipo);
        registro.setFormato(formato);
        registro.setFechaInicio(desde);
        registro.setFechaFin(hasta);
        registro.setRegistros(datos.registros());
        registro.setFechaEmision(emision);
        bitacoraRepository.save(registro);

        String nombre = (tipo == TipoReporte.VENTAS_CONSOLIDADAS ? "ventas_consolidadas_" : "cortes_de_caja_")
                + desde.format(NOMBRE_ARCHIVO) + "_" + hasta.format(NOMBRE_ARCHIVO) + "." + formato.getExtension();
        return new ArchivoReporte(nombre, formato.getContentType(), contenido);
    }

    // ------------------------------------------------------------------
    // Consolidación
    // ------------------------------------------------------------------

    private DatosReporte consolidarVentas(LocalDate desde, LocalDate hasta, LocalDateTime emision, Usuario usuario) {
        Specification<Ticket> spec = (root, query, cb) -> {
            List<Predicate> ps = new ArrayList<>();
            ps.add(cb.greaterThanOrEqualTo(root.get("fecha"), desde.atStartOfDay()));
            ps.add(cb.lessThan(root.get("fecha"), hasta.plusDays(1).atStartOfDay()));
            return cb.and(ps.toArray(new Predicate[0]));
        };
        List<Ticket> tickets = ticketRepository.findAll(spec, Sort.by(Sort.Direction.ASC, "fecha", "id"));

        // Pagos de esas ventas: subtotales por método y etiqueta de método por venta
        Map<MetodoPago, BigDecimal> porMetodo = nuevoAcumulado();
        Map<Long, EnumMap<MetodoPago, Boolean>> metodosPorPedido = new HashMap<>();
        List<Long> ids = tickets.stream().map(t -> t.getPedido().getId()).toList();
        for (int i = 0; i < ids.size(); i += LOTE_IDS) {
            List<Long> lote = ids.subList(i, Math.min(i + LOTE_IDS, ids.size()));
            for (Pago p : pagoRepository.findByPedido_IdIn(lote)) {
                porMetodo.merge(p.getMetodo(), p.getMonto(), BigDecimal::add);
                metodosPorPedido.computeIfAbsent(p.getPedido().getId(), k -> new EnumMap<>(MetodoPago.class))
                        .put(p.getMetodo(), Boolean.TRUE);
            }
        }

        BigDecimal total = BigDecimal.ZERO;
        List<FilaVenta> filas = new ArrayList<>();
        for (Ticket t : tickets) {
            EnumMap<MetodoPago, Boolean> usados = metodosPorPedido.get(t.getPedido().getId());
            String metodos = usados == null ? "-" : String.join(" + ",
                    usados.keySet().stream().map(MetodoPago::getEtiqueta).toList());
            filas.add(new FilaVenta(t.getFolio(), t.getPedido().getFolio(), t.getFecha(),
                    t.getCajero().getNombreCompleto(), metodos, t.getTotal()));
            total = total.add(t.getTotal());
        }
        return new DatosReporte(TipoReporte.VENTAS_CONSOLIDADAS, desde, hasta, emision, usuario.getNombreCompleto(),
                negocioNombre, negocioRfc, negocioDireccion, filas, List.of(), porMetodo, total, filas.size());
    }

    private DatosReporte consolidarCortes(LocalDate desde, LocalDate hasta, LocalDateTime emision, Usuario usuario) {
        // Cortes confirmados: turnos cerrados dentro del periodo
        Specification<TurnoCaja> spec = (root, query, cb) -> cb.and(
                cb.equal(root.get("estado"), EstadoTurno.CERRADO),
                cb.greaterThanOrEqualTo(root.get("fechaCierre"), desde.atStartOfDay()),
                cb.lessThan(root.get("fechaCierre"), hasta.plusDays(1).atStartOfDay()));
        List<TurnoCaja> turnos = turnoRepository.findAll(spec, Sort.by(Sort.Direction.ASC, "fechaCierre", "id"));

        Map<MetodoPago, BigDecimal> porMetodo = nuevoAcumulado();
        BigDecimal total = BigDecimal.ZERO;
        List<FilaCorte> filas = new ArrayList<>();
        for (TurnoCaja t : turnos) {
            BigDecimal ef = cero(t.getTotalEfectivo());
            BigDecimal ta = cero(t.getTotalTarjeta());
            BigDecimal tr = cero(t.getTotalTransferencia());
            BigDecimal ventas = ef.add(ta).add(tr);
            porMetodo.merge(MetodoPago.EFECTIVO, ef, BigDecimal::add);
            porMetodo.merge(MetodoPago.TARJETA, ta, BigDecimal::add);
            porMetodo.merge(MetodoPago.TRANSFERENCIA, tr, BigDecimal::add);
            total = total.add(ventas);
            filas.add(new FilaCorte(t.getId(), t.getUsuario().getNombreCompleto(), t.getFechaApertura(),
                    t.getFechaCierre(), ef, ta, tr, ventas, cero(t.getEfectivoEsperado()),
                    t.getEfectivoContado(), t.getDiferencia()));
        }
        return new DatosReporte(TipoReporte.CORTES_CAJA, desde, hasta, emision, usuario.getNombreCompleto(),
                negocioNombre, negocioRfc, negocioDireccion, List.of(), filas, porMetodo, total, filas.size());
    }

    private Map<MetodoPago, BigDecimal> nuevoAcumulado() {
        Map<MetodoPago, BigDecimal> mapa = new EnumMap<>(MetodoPago.class);
        for (MetodoPago m : MetodoPago.values()) {
            mapa.put(m, BigDecimal.ZERO);
        }
        return mapa;
    }

    private BigDecimal cero(BigDecimal valor) {
        return valor == null ? BigDecimal.ZERO : valor;
    }

    // Precondición: sesión iniciada con rol Administrador o Contador activo (CU-01, RNF-10)
    private Usuario obtenerAutorizado(String nombreUsuario) {
        if (nombreUsuario == null || nombreUsuario.isBlank()) {
            throw new IllegalArgumentException(MSG_SEGURIDAD);
        }
        Usuario usuario = usuarioRepository.findByNombreUsuario(nombreUsuario)
                .orElseThrow(() -> new IllegalArgumentException(MSG_SEGURIDAD));
        if (!Boolean.TRUE.equals(usuario.getActivo())
                || (usuario.getRol() != Rol.ADMIN && usuario.getRol() != Rol.CONTADOR)) {
            throw new IllegalArgumentException(MSG_SEGURIDAD);
        }
        return usuario;
    }
}
