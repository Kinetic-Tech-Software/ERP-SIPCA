package com.kinetictech.sipca.service;

import com.kinetictech.sipca.model.EstadoOrden;
import com.kinetictech.sipca.model.EstadoTurno;
import com.kinetictech.sipca.model.MetodoPago;
import com.kinetictech.sipca.model.OrdenPreparacion;
import com.kinetictech.sipca.model.Pago;
import com.kinetictech.sipca.model.Pedido;
import com.kinetictech.sipca.model.Rol;
import com.kinetictech.sipca.model.Ticket;
import com.kinetictech.sipca.model.TurnoCaja;
import com.kinetictech.sipca.model.Usuario;
import com.kinetictech.sipca.repository.OrdenPreparacionRepository;
import com.kinetictech.sipca.repository.PagoRepository;
import com.kinetictech.sipca.repository.TicketRepository;
import com.kinetictech.sipca.repository.TurnoCajaRepository;
import com.kinetictech.sipca.repository.UsuarioRepository;
import com.kinetictech.sipca.service.CobroService.LineaCobro;
import com.kinetictech.sipca.service.CobroService.PagoTicket;
import com.kinetictech.sipca.service.CobroService.TicketVenta;
import com.kinetictech.sipca.service.CorteCajaService.ReporteTurno;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Módulo de Reportes - CU-19: Historial de Ventas y Cortes (RF-14, RNF-09, RNF-10).
 * Todo es de solo lectura: ninguna operación modifica los registros originales.
 */
@Service
public class HistorialService {

    public static final String MSG_SIN_RESULTADOS =
            "No se encontraron ventas ni cortes de caja en el rango o criterios seleccionados";
    public static final String MSG_RANGO_INVALIDO = "La fecha inicial no puede ser mayor que la fecha final";

    private static final String MSG_SEGURIDAD = "No se puede realizar esta acción por seguridad";
    // Tope de filas por consulta para no saturar la pantalla; se avisa si se alcanza
    public static final int MAX_FILAS = 500;

    private final TicketRepository ticketRepository;
    private final TurnoCajaRepository turnoRepository;
    private final PagoRepository pagoRepository;
    private final OrdenPreparacionRepository ordenRepository;
    private final UsuarioRepository usuarioRepository;
    private final CorteCajaService corteService;

    private final String negocioNombre;
    private final String negocioRfc;
    private final String negocioDireccion;

    public HistorialService(
            TicketRepository ticketRepository,
            TurnoCajaRepository turnoRepository,
            PagoRepository pagoRepository,
            OrdenPreparacionRepository ordenRepository,
            UsuarioRepository usuarioRepository,
            CorteCajaService corteService,
            @Value("${sipca.negocio.nombre:SIPCA}") String negocioNombre,
            @Value("${sipca.negocio.rfc:}") String negocioRfc,
            @Value("${sipca.negocio.direccion:Chilpancingo de los Bravo, Guerrero}") String negocioDireccion) {
        this.ticketRepository = ticketRepository;
        this.turnoRepository = turnoRepository;
        this.pagoRepository = pagoRepository;
        this.ordenRepository = ordenRepository;
        this.usuarioRepository = usuarioRepository;
        this.corteService = corteService;
        this.negocioNombre = negocioNombre;
        this.negocioRfc = negocioRfc;
        this.negocioDireccion = negocioDireccion;
    }

    // ------------------------------------------------------------------
    // Tipos de datos que viajan entre servicio y vista
    // ------------------------------------------------------------------

    /** Criterios del paso 3. Todos son opcionales. */
    public record FiltroVentas(LocalDate desde, LocalDate hasta, String folio, Long idCajero, EstadoOrden estadoSurtido) {
    }

    public record FiltroCortes(LocalDate desde, LocalDate hasta, String folio, Long idCajero) {
    }

    public record CajeroOpcion(Long id, String nombre) {
    }

    public record VentaHistorial(
            Long idTicket, String folioTicket, String folioPedido, LocalDateTime fecha, String cajero,
            String metodosPago, BigDecimal total, String estadoSurtido) {
    }

    public record CorteHistorial(
            Long idTurno, LocalDateTime apertura, LocalDateTime cierre, String cajero,
            BigDecimal totalVentas, BigDecimal efectivoEsperado, BigDecimal diferencia) {
    }

    /** Resultado de una consulta; {@code truncado} indica que había más filas que {@link #MAX_FILAS}. */
    public record Resultado<T>(List<T> filas, boolean truncado) {
    }

    public static class FiltroInvalidoException extends IllegalArgumentException {
        public FiltroInvalidoException(String mensaje) {
            super(mensaje);
        }
    }

    // ------------------------------------------------------------------
    // Paso 2 y 4: consulta (los registros más recientes primero)
    // ------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<CajeroOpcion> listarCajeros(String nombreUsuario) {
        obtenerAutorizado(nombreUsuario);
        return usuarioRepository.findByRolOrderByNombreCompletoAsc(Rol.CAJERO).stream()
                .map(u -> new CajeroOpcion(u.getId(), u.getNombreCompleto()))
                .toList();
    }

    @Transactional(readOnly = true)
    public Resultado<VentaHistorial> buscarVentas(FiltroVentas filtro, String nombreUsuario) {
        obtenerAutorizado(nombreUsuario);
        validarRango(filtro.desde(), filtro.hasta());

        Specification<Ticket> spec = (root, query, cb) -> {
            List<Predicate> ps = new ArrayList<>();
            if (filtro.desde() != null) {
                ps.add(cb.greaterThanOrEqualTo(root.get("fecha"), filtro.desde().atStartOfDay()));
            }
            if (filtro.hasta() != null) {
                ps.add(cb.lessThan(root.get("fecha"), filtro.hasta().plusDays(1).atStartOfDay()));
            }
            if (filtro.folio() != null && !filtro.folio().isBlank()) {
                String patron = "%" + escaparLike(filtro.folio().trim().toLowerCase()) + "%";
                ps.add(cb.or(
                        cb.like(cb.lower(root.get("folio")), patron, '\\'),
                        cb.like(cb.lower(root.get("pedido").get("folio")), patron, '\\')));
            }
            if (filtro.idCajero() != null) {
                ps.add(cb.equal(root.get("cajero").get("id"), filtro.idCajero()));
            }
            if (filtro.estadoSurtido() != null) {
                Subquery<Long> sub = query.subquery(Long.class);
                Root<OrdenPreparacion> o = sub.from(OrdenPreparacion.class);
                sub.select(o.get("pedido").get("id")).where(cb.equal(o.get("estado"), filtro.estadoSurtido()));
                ps.add(root.get("pedido").get("id").in(sub));
            }
            return cb.and(ps.toArray(new Predicate[0]));
        };

        List<Ticket> tickets = ticketRepository
                .findAll(spec, PageRequest.of(0, MAX_FILAS + 1, Sort.by(Sort.Direction.DESC, "fecha", "id")))
                .getContent();
        boolean truncado = tickets.size() > MAX_FILAS;
        if (truncado) {
            tickets = tickets.subList(0, MAX_FILAS);
        }
        if (tickets.isEmpty()) {
            return new Resultado<>(List.of(), false);
        }

        Set<Long> idsPedido = tickets.stream().map(t -> t.getPedido().getId()).collect(Collectors.toSet());
        Map<Long, String> metodos = metodosPorPedido(idsPedido);
        Map<Long, EstadoOrden> surtido = new HashMap<>();
        for (OrdenPreparacion o : ordenRepository.findByPedido_IdIn(idsPedido)) {
            surtido.put(o.getPedido().getId(), o.getEstado());
        }

        List<VentaHistorial> filas = tickets.stream()
                .map(t -> new VentaHistorial(
                        t.getId(), t.getFolio(), t.getPedido().getFolio(), t.getFecha(),
                        t.getCajero().getNombreCompleto(), metodos.getOrDefault(t.getPedido().getId(), "-"),
                        t.getTotal(),
                        surtido.containsKey(t.getPedido().getId())
                                ? surtido.get(t.getPedido().getId()).getEtiqueta() : "-"))
                .toList();
        return new Resultado<>(filas, truncado);
    }

    @Transactional(readOnly = true)
    public Resultado<CorteHistorial> buscarCortes(FiltroCortes filtro, String nombreUsuario) {
        obtenerAutorizado(nombreUsuario);
        validarRango(filtro.desde(), filtro.hasta());

        Long numeroTurno = null;
        if (filtro.folio() != null && !filtro.folio().isBlank()) {
            String limpio = filtro.folio().trim().replaceFirst("^#", "");
            try {
                numeroTurno = Long.parseLong(limpio);
            } catch (NumberFormatException ex) {
                throw new FiltroInvalidoException("El folio de un corte es el número de turno (solo dígitos)");
            }
        }
        final Long turnoBuscado = numeroTurno;

        // Solo cortes confirmados: turnos cerrados
        Specification<TurnoCaja> spec = (root, query, cb) -> {
            List<Predicate> ps = new ArrayList<>();
            ps.add(cb.equal(root.get("estado"), EstadoTurno.CERRADO));
            if (filtro.desde() != null) {
                ps.add(cb.greaterThanOrEqualTo(root.get("fechaCierre"), filtro.desde().atStartOfDay()));
            }
            if (filtro.hasta() != null) {
                ps.add(cb.lessThan(root.get("fechaCierre"), filtro.hasta().plusDays(1).atStartOfDay()));
            }
            if (turnoBuscado != null) {
                ps.add(cb.equal(root.get("id"), turnoBuscado));
            }
            if (filtro.idCajero() != null) {
                ps.add(cb.equal(root.get("usuario").get("id"), filtro.idCajero()));
            }
            return cb.and(ps.toArray(new Predicate[0]));
        };

        List<TurnoCaja> turnos = turnoRepository
                .findAll(spec, PageRequest.of(0, MAX_FILAS + 1, Sort.by(Sort.Direction.DESC, "fechaCierre", "id")))
                .getContent();
        boolean truncado = turnos.size() > MAX_FILAS;
        if (truncado) {
            turnos = turnos.subList(0, MAX_FILAS);
        }

        List<CorteHistorial> filas = turnos.stream()
                .map(t -> new CorteHistorial(
                        t.getId(), t.getFechaApertura(), t.getFechaCierre(), t.getUsuario().getNombreCompleto(),
                        suma(t.getTotalEfectivo(), t.getTotalTarjeta(), t.getTotalTransferencia()),
                        t.getEfectivoEsperado() != null ? t.getEfectivoEsperado() : BigDecimal.ZERO,
                        t.getDiferencia()))
                .toList();
        return new Resultado<>(filas, truncado);
    }

    // ------------------------------------------------------------------
    // Pasos 5 y 6: detalle en solo lectura
    // ------------------------------------------------------------------

    @Transactional(readOnly = true)
    public TicketVenta consultarVenta(Long idTicket, String nombreUsuario) {
        obtenerAutorizado(nombreUsuario);
        Ticket t = ticketRepository.findById(idTicket)
                .orElseThrow(() -> new IllegalArgumentException(MSG_SEGURIDAD));
        Pedido pedido = t.getPedido();

        List<LineaCobro> lineas = pedido.getDetalles().stream()
                .map(d -> new LineaCobro(
                        d.getProducto().getCodigo(), d.getProducto().getNombre(), d.getCantidad(),
                        d.getPrecioUnitario(), d.getSubtotal()))
                .toList();

        // Un pedido pagado con varios métodos genera una fila de pago por método
        Map<MetodoPago, BigDecimal[]> acumulado = new EnumMap<>(MetodoPago.class);
        for (Pago p : pagoRepository.findByPedido_IdIn(Set.of(pedido.getId()))) {
            BigDecimal[] valores = acumulado.computeIfAbsent(p.getMetodo(),
                    k -> new BigDecimal[] {BigDecimal.ZERO, BigDecimal.ZERO});
            valores[0] = valores[0].add(p.getMonto());
            valores[1] = valores[1].add(p.getMontoRecibido());
        }
        List<PagoTicket> pagos = acumulado.entrySet().stream()
                .map(e -> new PagoTicket(e.getKey(), e.getValue()[0], e.getValue()[1]))
                .toList();

        return new TicketVenta(
                t.getFolio(), pedido.getFolio(), t.getFecha(), negocioNombre, negocioRfc, negocioDireccion,
                t.getCajero().getNombreCompleto(), pedido.getClienteNombre(), lineas,
                t.getSubtotal(), t.getImpuestos(), t.getTotal(), pagos, t.getMontoRecibido(), t.getCambio());
    }

    @Transactional(readOnly = true)
    public ReporteTurno consultarCorte(Long idTurno, String nombreUsuario) {
        obtenerAutorizado(nombreUsuario);
        return corteService.consultarTurnoCerrado(idTurno);
    }

    // ------------------------------------------------------------------
    // Internos
    // ------------------------------------------------------------------

    private Map<Long, String> metodosPorPedido(Set<Long> idsPedido) {
        Map<Long, EnumMap<MetodoPago, Boolean>> porPedido = new HashMap<>();
        for (Pago p : pagoRepository.findByPedido_IdIn(idsPedido)) {
            porPedido.computeIfAbsent(p.getPedido().getId(), k -> new EnumMap<>(MetodoPago.class))
                    .put(p.getMetodo(), Boolean.TRUE);
        }
        Map<Long, String> etiquetas = new HashMap<>();
        porPedido.forEach((id, metodos) -> etiquetas.put(id,
                metodos.keySet().stream().map(MetodoPago::getEtiqueta).collect(Collectors.joining(" + "))));
        return etiquetas;
    }

    private BigDecimal suma(BigDecimal... valores) {
        BigDecimal total = BigDecimal.ZERO;
        for (BigDecimal v : valores) {
            if (v != null) {
                total = total.add(v);
            }
        }
        return total;
    }

    private void validarRango(LocalDate desde, LocalDate hasta) {
        if (desde != null && hasta != null && desde.isAfter(hasta)) {
            throw new FiltroInvalidoException(MSG_RANGO_INVALIDO);
        }
    }

    // Los comodines del usuario (% y _) se tratan como texto literal
    private String escaparLike(String texto) {
        return texto.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    // Precondición: sesión iniciada con rol Administrador o Contador activo (CU-01)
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
