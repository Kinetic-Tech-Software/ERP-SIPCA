package com.kinetictech.sipca.service;

import com.kinetictech.sipca.model.BitacoraPedido;
import com.kinetictech.sipca.model.DetallePedido;
import com.kinetictech.sipca.model.EstadoPedido;
import com.kinetictech.sipca.model.EstadoTurno;
import com.kinetictech.sipca.model.Existencia;
import com.kinetictech.sipca.model.MetodoPago;
import com.kinetictech.sipca.model.ModalidadPedido;
import com.kinetictech.sipca.model.MovimientoInventario;
import com.kinetictech.sipca.model.OrdenPreparacion;
import com.kinetictech.sipca.model.Pago;
import com.kinetictech.sipca.model.Pedido;
import com.kinetictech.sipca.model.Rol;
import com.kinetictech.sipca.model.Ticket;
import com.kinetictech.sipca.model.TipoMovimiento;
import com.kinetictech.sipca.model.TurnoCaja;
import com.kinetictech.sipca.model.Usuario;
import com.kinetictech.sipca.repository.BitacoraPedidoRepository;
import com.kinetictech.sipca.repository.ExistenciaRepository;
import com.kinetictech.sipca.repository.MovimientoInventarioRepository;
import com.kinetictech.sipca.repository.OrdenPreparacionRepository;
import com.kinetictech.sipca.repository.PagoRepository;
import com.kinetictech.sipca.repository.PedidoRepository;
import com.kinetictech.sipca.repository.TicketRepository;
import com.kinetictech.sipca.repository.TurnoCajaRepository;
import com.kinetictech.sipca.repository.UsuarioRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * MO_03 - Gestión de Caja y Finanzas.
 * CU-14: Consultar Pedidos Pendientes (RF-15, RNF-06, RNF-10).
 * CU-15: Procesar Cobro (RF-13, RF-14, RF-16, RF-17, RF-18, RNF-08, RNF-09, RNF-10).
 */
@Service
public class CobroService {

    public static final String MSG_SIN_PENDIENTES = "No hay pedidos pendientes de cobro en este momento";
    public static final String MSG_PEDIDO_NO_DISPONIBLE = "El pedido seleccionado fue modificado o cancelado por Vitrina";
    public static final String MSG_MONTO_INSUFICIENTE = "El monto recibido es menor al total a pagar";
    public static final String MSG_SIN_TURNO = "Debe abrir un turno de caja para procesar cobros";

    private static final String MSG_SEGURIDAD = "No se puede realizar esta acción por seguridad";
    private static final BigDecimal MAX_MONTO = new BigDecimal("9999999999.99");
    // Los precios del catálogo se manejan con impuestos incluidos y la ERS no define una tasa:
    // el ticket muestra "Impuestos: $0.00". Si se define una tasa, se calcula aquí.
    private static final BigDecimal IMPUESTOS = BigDecimal.ZERO.setScale(2);

    private final PedidoRepository pedidoRepository;
    private final TurnoCajaRepository turnoRepository;
    private final ExistenciaRepository existenciaRepository;
    private final PagoRepository pagoRepository;
    private final TicketRepository ticketRepository;
    private final MovimientoInventarioRepository movimientoRepository;
    private final OrdenPreparacionRepository ordenRepository;
    private final BitacoraPedidoRepository bitacoraRepository;
    private final UsuarioRepository usuarioRepository;

    private final String negocioNombre;
    private final String negocioRfc;
    private final String negocioDireccion;

    @PersistenceContext
    private EntityManager entityManager;

    public CobroService(
            PedidoRepository pedidoRepository,
            TurnoCajaRepository turnoRepository,
            ExistenciaRepository existenciaRepository,
            PagoRepository pagoRepository,
            TicketRepository ticketRepository,
            MovimientoInventarioRepository movimientoRepository,
            OrdenPreparacionRepository ordenRepository,
            BitacoraPedidoRepository bitacoraRepository,
            UsuarioRepository usuarioRepository,
            @Value("${sipca.negocio.nombre:SIPCA}") String negocioNombre,
            @Value("${sipca.negocio.rfc:}") String negocioRfc,
            @Value("${sipca.negocio.direccion:Chilpancingo de los Bravo, Guerrero}") String negocioDireccion) {
        this.pedidoRepository = pedidoRepository;
        this.turnoRepository = turnoRepository;
        this.existenciaRepository = existenciaRepository;
        this.pagoRepository = pagoRepository;
        this.ticketRepository = ticketRepository;
        this.movimientoRepository = movimientoRepository;
        this.ordenRepository = ordenRepository;
        this.bitacoraRepository = bitacoraRepository;
        this.usuarioRepository = usuarioRepository;
        this.negocioNombre = negocioNombre;
        this.negocioRfc = negocioRfc;
        this.negocioDireccion = negocioDireccion;
    }

    // ------------------------------------------------------------------
    // Tipos de datos que viajan entre servicio y vista
    // ------------------------------------------------------------------

    /** Renglón de la bandeja de Caja (CU-14 paso 2). */
    public record PedidoPendiente(
            Long id, String folio, LocalDateTime fecha, ModalidadPedido modalidad, String cliente,
            BigDecimal pesoTotalKg, BigDecimal total, EstadoPedido estado, String vendedor,
            LocalDateTime fechaModificacion) {
    }

    public record LineaCobro(
            String codigo, String nombre, BigDecimal cantidad, BigDecimal precioUnitario, BigDecimal subtotal) {
    }

    /** Detalle completo del pedido seleccionado (CU-14 paso 4 y pantalla de cobro CU-15). */
    public record PedidoParaCobro(
            Long id, String folio, ModalidadPedido modalidad, String cliente, String telefono, String direccion,
            BigDecimal pesoTotalKg, BigDecimal total, EstadoPedido estado, List<LineaCobro> lineas) {
    }

    /** Importe que entrega el cliente con un método de pago. */
    public record PagoCaptura(MetodoPago metodo, BigDecimal montoRecibido) {
    }

    public record PagoTicket(MetodoPago metodo, BigDecimal montoAplicado, BigDecimal montoRecibido) {
    }

    /** Nota / Ticket de compra (CU-15 paso 6). */
    public record TicketVenta(
            String folio, String folioPedido, LocalDateTime fecha, String negocio, String rfc,
            String direccionNegocio, String cajero, String cliente, List<LineaCobro> lineas,
            BigDecimal subtotal, BigDecimal impuestos, BigDecimal total, List<PagoTicket> pagos,
            BigDecimal montoRecibido, BigDecimal cambio) {
    }

    /** Precondición de CU-14 / CU-15: el cajero no tiene un turno abierto. */
    public static class TurnoNoActivoException extends IllegalStateException {
        public TurnoNoActivoException() {
            super(MSG_SIN_TURNO);
        }
    }

    /** CU-14 FA-002: el pedido fue modificado, cancelado o ya lo tomó otro cajero. */
    public static class PedidoNoDisponibleException extends IllegalStateException {
        public PedidoNoDisponibleException() {
            super(MSG_PEDIDO_NO_DISPONIBLE);
        }

        public PedidoNoDisponibleException(String mensaje) {
            super(mensaje);
        }
    }

    /** Error de captura del cobro: la vista mantiene la pantalla abierta para corregir. */
    public static class CobroInvalidoException extends IllegalArgumentException {
        public CobroInvalidoException(String mensaje) {
            super(mensaje);
        }
    }

    /** CU-15 FA-002: la suma de los pagos no cubre el total. */
    public static class MontoInsuficienteException extends CobroInvalidoException {
        public MontoInsuficienteException() {
            super(MSG_MONTO_INSUFICIENTE);
        }
    }

    /** No hay existencia para descontar al confirmar el pago; se revierte toda la operación (RNF-08). */
    public static class ExistenciaInsuficienteException extends IllegalStateException {
        public ExistenciaInsuficienteException(String codigo, String nombre, BigDecimal disponible) {
            super("No hay existencia suficiente de " + codigo + " · " + nombre
                    + " para concretar el cobro (disponible: "
                    + disponible.stripTrailingZeros().toPlainString()
                    + "). Avise a Administración; el cobro no se registró.");
        }
    }

    // ------------------------------------------------------------------
    // CU-14: Consultar Pedidos Pendientes
    // ------------------------------------------------------------------

    // Pasos 1 y 2: pedidos por cobrar ordenados cronológicamente (los más antiguos primero)
    @Transactional(readOnly = true)
    public List<PedidoPendiente> listarPendientes(String nombreUsuario) {
        Usuario cajero = obtenerCajero(nombreUsuario);
        if (turnoRepository.findFirstByUsuario_IdAndEstado(cajero.getId(), EstadoTurno.ABIERTO).isEmpty()) {
            throw new TurnoNoActivoException();
        }
        return pedidoRepository.buscarBandejaDeCobro(cajero.getId()).stream()
                .map(p -> new PedidoPendiente(
                        p.getId(), p.getFolio(), p.getFechaCreacion(), p.getModalidad(),
                        p.getClienteNombre(), p.getPesoTotalKg(), p.getTotal(), p.getEstado(),
                        p.getUsuario().getNombreCompleto(), p.getFechaModificacion()))
                .toList();
    }

    // Paso 4: verifica en tiempo real que el pedido siga pendiente y devuelve su detalle completo
    @Transactional(readOnly = true)
    public PedidoParaCobro consultarDetalle(Long idPedido, LocalDateTime modificacionVista, String nombreUsuario) {
        Usuario cajero = obtenerCajero(nombreUsuario);
        Pedido pedido = pedidoRepository.findById(idPedido).orElseThrow(PedidoNoDisponibleException::new);
        validarDisponible(pedido, cajero, modificacionVista);
        return aPedidoParaCobro(pedido);
    }

    // Paso 5: "Proceder al Cobro". Bloquea el pedido (estado En cobro) para que Vitrina ya no lo edite
    @Transactional
    public PedidoParaCobro iniciarCobro(Long idPedido, LocalDateTime modificacionVista, String nombreUsuario) {
        Usuario cajero = obtenerCajero(nombreUsuario);
        exigirTurnoAbierto(cajero);

        Pedido pedido = pedidoRepository.buscarParaActualizar(idPedido)
                .orElseThrow(PedidoNoDisponibleException::new);
        validarDisponible(pedido, cajero, modificacionVista);

        if (pedido.getEstado() == EstadoPedido.PENDIENTE_COBRO) {
            pedido.setEstado(EstadoPedido.EN_COBRO);
            pedido.setUsuarioCobro(cajero);
            pedidoRepository.save(pedido);
            registrarBitacora(pedido, cajero, "INICIO_COBRO",
                    "Pedido " + pedido.getFolio() + " abierto para cobro | total: " + pedido.getTotal().toPlainString(),
                    LocalDateTime.now());
        }
        return aPedidoParaCobro(pedido);
    }

    // El cajero sale de la pantalla de cobro sin concretar: el pedido vuelve a la bandeja
    @Transactional
    public void liberarCobro(Long idPedido, String nombreUsuario) {
        Usuario cajero = obtenerCajero(nombreUsuario);
        pedidoRepository.buscarParaActualizar(idPedido).ifPresent(pedido -> {
            if (pedido.getEstado() == EstadoPedido.EN_COBRO && esCajeroDelCobro(pedido, cajero)) {
                pedido.setEstado(EstadoPedido.PENDIENTE_COBRO);
                pedido.setUsuarioCobro(null);
                pedidoRepository.save(pedido);
                registrarBitacora(pedido, cajero, "LIBERACION_COBRO",
                        "Pedido " + pedido.getFolio() + " regresó a la bandeja de cobro",
                        LocalDateTime.now());
            }
        });
    }

    // ------------------------------------------------------------------
    // CU-15: Procesar Cobro
    // ------------------------------------------------------------------

    /**
     * Pasos 2 a 6 en una sola transacción atómica (RNF-08): registra los pagos, descuenta el
     * inventario, marca el pedido como Pagado, genera la orden de preparación para Producción y
     * emite el ticket. Si algo falla se revierte todo y el pedido queda En cobro.
     */
    @Transactional
    public TicketVenta cobrar(Long idPedido, List<PagoCaptura> pagos, String nombreUsuario) {
        Usuario cajero = obtenerCajero(nombreUsuario);
        // El turno se bloquea: un cobro y el corte de caja no pueden cruzarse
        TurnoCaja turno = turnoRepository.buscarParaActualizar(cajero.getId(), EstadoTurno.ABIERTO)
                .orElseThrow(TurnoNoActivoException::new);

        Pedido pedido = pedidoRepository.buscarParaActualizar(idPedido)
                .orElseThrow(PedidoNoDisponibleException::new);
        if (pedido.getEstado() == EstadoPedido.PAGADO) {
            throw new PedidoNoDisponibleException("El pedido ya fue cobrado.");
        }
        if (pedido.getEstado() != EstadoPedido.EN_COBRO || !esCajeroDelCobro(pedido, cajero)) {
            throw new PedidoNoDisponibleException();
        }

        // Paso 2 / FA-002: el monto debe cubrir el total y se calcula el cambio
        BigDecimal total = pedido.getTotal();
        Map<MetodoPago, BigDecimal> recibido = normalizarPagos(pagos);
        BigDecimal sumaRecibido = recibido.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        if (sumaRecibido.compareTo(total) < 0) {
            throw new MontoInsuficienteException();
        }
        BigDecimal efectivo = recibido.getOrDefault(MetodoPago.EFECTIVO, BigDecimal.ZERO);
        BigDecimal noEfectivo = sumaRecibido.subtract(efectivo);
        if (noEfectivo.compareTo(total) > 0) {
            // De una tarjeta o transferencia no se devuelve cambio
            throw new CobroInvalidoException(
                    "Los pagos con tarjeta o transferencia no pueden exceder el total a pagar.");
        }
        BigDecimal efectivoAplicado = total.subtract(noEfectivo);
        if (efectivo.signum() > 0 && efectivoAplicado.signum() == 0) {
            throw new CobroInvalidoException(
                    "El pago con tarjeta o transferencia ya cubre el total; no capture efectivo.");
        }
        BigDecimal cambio = sumaRecibido.subtract(total);

        LocalDateTime ahora = LocalDateTime.now();

        // Paso 5 (RF-13): descuenta del inventario bajo bloqueo de filas, siempre en el mismo orden
        List<DetallePedido> partidas = new ArrayList<>(pedido.getDetalles());
        partidas.sort(Comparator.comparing(d -> d.getProducto().getId()));
        for (DetallePedido d : partidas) {
            Existencia existencia = existenciaRepository.buscarParaActualizar(d.getProducto().getId()).orElse(null);
            BigDecimal disponible = existencia != null && existencia.getCantidad() != null
                    ? existencia.getCantidad() : BigDecimal.ZERO;
            if (existencia == null || disponible.compareTo(d.getCantidad()) < 0) {
                throw new ExistenciaInsuficienteException(
                        d.getProducto().getCodigo(), d.getProducto().getNombre(), disponible.max(BigDecimal.ZERO));
            }
            existencia.setCantidad(disponible.subtract(d.getCantidad()));
            existencia.setActualizado(ahora);
            existenciaRepository.save(existencia);

            MovimientoInventario mov = new MovimientoInventario();
            mov.setProducto(d.getProducto());
            mov.setTipo(TipoMovimiento.SALIDA_VENTA);
            mov.setCantidad(d.getCantidad());
            mov.setPedido(pedido);
            mov.setFecha(ahora);
            movimientoRepository.save(mov);
        }

        // Paso 4: pago con sello de tiempo, un registro por método (el efectivo se aplica neto del cambio)
        List<PagoTicket> pagosTicket = new ArrayList<>();
        for (Map.Entry<MetodoPago, BigDecimal> e : recibido.entrySet()) {
            BigDecimal aplicado = e.getKey() == MetodoPago.EFECTIVO ? efectivoAplicado : e.getValue();
            Pago pago = new Pago();
            pago.setPedido(pedido);
            pago.setTurno(turno);
            pago.setMetodo(e.getKey());
            pago.setMonto(aplicado);
            pago.setMontoRecibido(e.getValue());
            pago.setFecha(ahora);
            pagoRepository.save(pago);
            pagosTicket.add(new PagoTicket(e.getKey(), aplicado, e.getValue()));
        }

        pedido.setEstado(EstadoPedido.PAGADO);
        pedido.setFechaPago(ahora);
        pedidoRepository.save(pedido);

        // Paso 5: ticket de preparación / remisión para Producción (CU-17)
        OrdenPreparacion orden = new OrdenPreparacion();
        orden.setPedido(pedido);
        orden.setFechaCreacion(ahora);
        ordenRepository.save(orden);

        // Paso 6: ticket con folio consecutivo (se toma al final para no dejar huecos si algo falló)
        Ticket ticket = new Ticket();
        ticket.setFolio(generarFolioTicket());
        ticket.setPedido(pedido);
        ticket.setTurno(turno);
        ticket.setCajero(cajero);
        ticket.setFecha(ahora);
        ticket.setImpuestos(IMPUESTOS);
        ticket.setSubtotal(total.subtract(IMPUESTOS));
        ticket.setTotal(total);
        ticket.setMontoRecibido(sumaRecibido);
        ticket.setCambio(cambio);
        ticketRepository.save(ticket);

        registrarBitacora(pedido, cajero, "COBRO",
                "Ticket " + ticket.getFolio() + " | total: " + total.toPlainString()
                        + " | recibido: " + sumaRecibido.toPlainString()
                        + " | cambio: " + cambio.toPlainString()
                        + " | turno: " + turno.getId(),
                ahora);

        List<LineaCobro> lineas = aLineas(pedido);
        return new TicketVenta(
                ticket.getFolio(), pedido.getFolio(), ahora, negocioNombre, negocioRfc, negocioDireccion,
                cajero.getNombreCompleto(), pedido.getClienteNombre(), lineas,
                ticket.getSubtotal(), ticket.getImpuestos(), total, pagosTicket, sumaRecibido, cambio);
    }

    // FA-001: el cliente decide no concretar la compra; motivo obligatorio y sin tocar el stock
    @Transactional
    public void cancelarPedido(Long idPedido, String motivo, String nombreUsuario) {
        Usuario cajero = obtenerCajero(nombreUsuario);
        exigirTurnoAbierto(cajero);

        String texto = motivo == null ? "" : motivo.trim();
        if (texto.isEmpty()) {
            throw new CobroInvalidoException("El motivo de cancelación es obligatorio.");
        }
        if (texto.length() > 255) {
            throw new CobroInvalidoException("El motivo de cancelación no puede exceder 255 caracteres.");
        }

        Pedido pedido = pedidoRepository.buscarParaActualizar(idPedido)
                .orElseThrow(PedidoNoDisponibleException::new);
        if (pedido.getEstado() != EstadoPedido.EN_COBRO || !esCajeroDelCobro(pedido, cajero)) {
            throw new PedidoNoDisponibleException();
        }

        LocalDateTime ahora = LocalDateTime.now();
        pedido.setEstado(EstadoPedido.CANCELADO);
        pedido.setMotivoCancelacion(texto);
        pedido.setFechaCancelacion(ahora);
        pedidoRepository.save(pedido);
        registrarBitacora(pedido, cajero, "CANCELACION",
                "Pedido " + pedido.getFolio() + " cancelado en caja | motivo: " + texto, ahora);
    }

    // ------------------------------------------------------------------
    // Utilidades privadas
    // ------------------------------------------------------------------

    // Un método de pago por renglón; los montos en cero se ignoran
    private Map<MetodoPago, BigDecimal> normalizarPagos(List<PagoCaptura> pagos) {
        Map<MetodoPago, BigDecimal> resultado = new EnumMap<>(MetodoPago.class);
        if (pagos == null) {
            return resultado;
        }
        for (PagoCaptura captura : pagos) {
            if (captura == null || captura.metodo() == null || captura.montoRecibido() == null) {
                throw new CobroInvalidoException("Capture el método de pago y el monto recibido.");
            }
            if (captura.montoRecibido().signum() < 0) {
                throw new CobroInvalidoException("Los montos recibidos no pueden ser negativos.");
            }
            BigDecimal monto = captura.montoRecibido().setScale(2, RoundingMode.HALF_UP);
            if (monto.signum() == 0) {
                continue;
            }
            if (monto.compareTo(MAX_MONTO) > 0) {
                throw new CobroInvalidoException("El monto recibido excede el máximo permitido.");
            }
            if (resultado.put(captura.metodo(), monto) != null) {
                throw new CobroInvalidoException("Un método de pago aparece más de una vez.");
            }
        }
        return resultado;
    }

    // CU-14 FA-002: sigue disponible solo si no cambió de estado ni de contenido desde que se listó
    private void validarDisponible(Pedido pedido, Usuario cajero, LocalDateTime modificacionVista) {
        boolean pendiente = pedido.getEstado() == EstadoPedido.PENDIENTE_COBRO;
        boolean propio = pedido.getEstado() == EstadoPedido.EN_COBRO && esCajeroDelCobro(pedido, cajero);
        if (!pendiente && !propio) {
            throw new PedidoNoDisponibleException();
        }
        if (!Objects.equals(pedido.getFechaModificacion(), modificacionVista)) {
            throw new PedidoNoDisponibleException();
        }
    }

    private boolean esCajeroDelCobro(Pedido pedido, Usuario cajero) {
        return pedido.getUsuarioCobro() != null && pedido.getUsuarioCobro().getId().equals(cajero.getId());
    }

    private PedidoParaCobro aPedidoParaCobro(Pedido p) {
        return new PedidoParaCobro(
                p.getId(), p.getFolio(), p.getModalidad(), p.getClienteNombre(), p.getClienteTelefono(),
                p.getClienteDireccion(), p.getPesoTotalKg(), p.getTotal(), p.getEstado(), aLineas(p));
    }

    private List<LineaCobro> aLineas(Pedido p) {
        return p.getDetalles().stream()
                .map(d -> new LineaCobro(
                        d.getProducto().getCodigo(), d.getProducto().getNombre(), d.getCantidad(),
                        d.getPrecioUnitario(), d.getSubtotal()))
                .toList();
    }

    private String generarFolioTicket() {
        Number siguiente = (Number) entityManager
                .createNativeQuery("select nextval('seq_folio_ticket')")
                .getSingleResult();
        return String.format("T-%06d", siguiente.longValue());
    }

    private void exigirTurnoAbierto(Usuario cajero) {
        if (turnoRepository.findFirstByUsuario_IdAndEstado(cajero.getId(), EstadoTurno.ABIERTO).isEmpty()) {
            throw new TurnoNoActivoException();
        }
    }

    // Precondición: sesión iniciada con rol Cajero activo (CU-01, RNF-10)
    private Usuario obtenerCajero(String nombreUsuario) {
        if (nombreUsuario == null || nombreUsuario.isBlank()) {
            throw new IllegalArgumentException(MSG_SEGURIDAD);
        }
        Usuario usuario = usuarioRepository.findByNombreUsuario(nombreUsuario)
                .orElseThrow(() -> new IllegalArgumentException(MSG_SEGURIDAD));
        if (usuario.getRol() != Rol.CAJERO || !Boolean.TRUE.equals(usuario.getActivo())) {
            throw new IllegalArgumentException(MSG_SEGURIDAD);
        }
        return usuario;
    }

    // RNF-09: quién, qué y cuándo
    private void registrarBitacora(Pedido pedido, Usuario usuario, String accion, String detalle, LocalDateTime fecha) {
        BitacoraPedido registro = new BitacoraPedido();
        registro.setPedido(pedido);
        registro.setUsuario(usuario);
        registro.setAccion(accion);
        registro.setDetalle(detalle.length() > 1000 ? detalle.substring(0, 997) + "..." : detalle);
        registro.setFecha(fecha);
        bitacoraRepository.save(registro);
    }
}
