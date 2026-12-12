package com.kinetictech.sipca.service;

import com.kinetictech.sipca.model.BitacoraPedido;
import com.kinetictech.sipca.model.DetallePedido;
import com.kinetictech.sipca.model.EstadoOrden;
import com.kinetictech.sipca.model.IncidenciaProduccion;
import com.kinetictech.sipca.model.ModalidadPedido;
import com.kinetictech.sipca.model.OrdenPreparacion;
import com.kinetictech.sipca.model.Pedido;
import com.kinetictech.sipca.model.Rol;
import com.kinetictech.sipca.model.Usuario;
import com.kinetictech.sipca.repository.BitacoraPedidoRepository;
import com.kinetictech.sipca.repository.IncidenciaProduccionRepository;
import com.kinetictech.sipca.repository.OrdenPreparacionRepository;
import com.kinetictech.sipca.repository.UsuarioRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.annotation.Transactional;

/**
 * MO_05 - Control de Órdenes de Producción.
 * CU-17: Consultar Tickets de Producción (RF-29, RF-30, RNF-16).
 * CU-18: Marcar Pedido Listo / Reportar Incidencia (RF-31, RNF-06, RNF-16).
 *
 * RNF-16: ningún dato que viaja hacia Producción incluye precios ni montos.
 */
@Service
public class ProduccionService {

    public static final String MSG_SIN_TICKETS = "No hay pedidos pendientes de preparación en este momento";
    public static final String MSG_TICKET_NO_DISPONIBLE =
            "El ticket seleccionado ya fue entregado o no existe. Actualice la cola.";
    public static final String MSG_MOTIVO_OBLIGATORIO = "Describa el motivo de la incidencia";

    private static final String MSG_SEGURIDAD = "No se puede realizar esta acción por seguridad";
    private static final int MAX_MOTIVO = 500;

    // Tickets que siguen en la cola de Producción (todo lo que aún no se entregó)
    private static final Set<EstadoOrden> ESTADOS_EN_COLA =
            EnumSet.of(EstadoOrden.PENDIENTE, EstadoOrden.EN_PREPARACION, EstadoOrden.LISTA,
                    EstadoOrden.CON_INCIDENCIA);

    private final OrdenPreparacionRepository ordenRepository;
    private final IncidenciaProduccionRepository incidenciaRepository;
    private final BitacoraPedidoRepository bitacoraRepository;
    private final UsuarioRepository usuarioRepository;

    public ProduccionService(
            OrdenPreparacionRepository ordenRepository,
            IncidenciaProduccionRepository incidenciaRepository,
            BitacoraPedidoRepository bitacoraRepository,
            UsuarioRepository usuarioRepository) {
        this.ordenRepository = ordenRepository;
        this.incidenciaRepository = incidenciaRepository;
        this.bitacoraRepository = bitacoraRepository;
        this.usuarioRepository = usuarioRepository;
    }

    // ------------------------------------------------------------------
    // Tipos de datos que viajan entre servicio y vista (sin precios)
    // ------------------------------------------------------------------

    /** Renglón de la cola de Producción (CU-17 paso 2). */
    public record TicketCola(
            Long idOrden, String folioVenta, LocalDateTime fechaPago, ModalidadPedido modalidad,
            EstadoOrden estado, int articulos) {
    }

    /** Una línea a surtir: cantidad exacta y unidad de medida (CU-17 paso 4). */
    public record LineaSurtido(String codigo, String producto, BigDecimal cantidad, String unidad) {
    }

    public record DetalleTicket(
            Long idOrden, String folioVenta, LocalDateTime fechaPago, ModalidadPedido modalidad,
            String cliente, String direccionEntrega, EstadoOrden estado, String motivoIncidencia,
            List<LineaSurtido> lineas) {
    }

    /** Incidencia abierta que se muestra a Administración y Vitrina. */
    public record IncidenciaAbierta(
            Long id, String folioVenta, String producto, String motivo, String reportadoPor,
            LocalDateTime fecha) {
    }

    /** El ticket ya no está en la cola (otro operador lo entregó) o no existe. */
    public static class TicketNoDisponibleException extends IllegalStateException {
        public TicketNoDisponibleException() {
            super(MSG_TICKET_NO_DISPONIBLE);
        }
    }

    public static class IncidenciaInvalidaException extends IllegalArgumentException {
        public IncidenciaInvalidaException(String mensaje) {
            super(mensaje);
        }
    }

    // ------------------------------------------------------------------
    // CU-17: Consultar Tickets de Producción
    // ------------------------------------------------------------------

    // Pasos 1 y 2 (y FA-001 cuando la lista viene vacía)
    @Transactional(readOnly = true)
    public List<TicketCola> listarCola(String nombreUsuario) {
        obtenerOperadorProduccion(nombreUsuario);
        return ordenRepository.buscarCola(ESTADOS_EN_COLA).stream()
                .map(o -> new TicketCola(
                        o.getId(), o.getPedido().getFolio(), o.getPedido().getFechaPago(),
                        o.getPedido().getModalidad(), o.getEstado(), o.getPedido().getDetalles().size()))
                .toList();
    }

    // Pasos 3 y 4: detalle de surtido sin precios ni montos (RNF-16)
    @Transactional(readOnly = true)
    public DetalleTicket consultarDetalle(Long idOrden, String nombreUsuario) {
        obtenerOperadorProduccion(nombreUsuario);
        OrdenPreparacion orden = ordenRepository.findById(idOrden)
                .filter(o -> o.getEstado() != EstadoOrden.ENTREGADA)
                .orElseThrow(TicketNoDisponibleException::new);
        return aDetalle(orden);
    }

    // ------------------------------------------------------------------
    // CU-18: Marcar Pedido Listo
    // ------------------------------------------------------------------

    // Pasos 3 a 5: cambia a "Entregado", registra la hora y retira la orden de la cola
    @Transactional
    public void marcarListo(Long idOrden, String nombreUsuario) {
        Usuario operador = obtenerOperadorProduccion(nombreUsuario);
        OrdenPreparacion orden = ordenRepository.buscarParaActualizar(idOrden)
                .orElseThrow(TicketNoDisponibleException::new);
        if (orden.getEstado() == EstadoOrden.ENTREGADA) {
            throw new TicketNoDisponibleException();
        }

        LocalDateTime ahora = LocalDateTime.now();
        boolean veniaConIncidencia = orden.getEstado() == EstadoOrden.CON_INCIDENCIA;
        orden.setEstado(EstadoOrden.ENTREGADA);
        orden.setFechaEntrega(ahora);
        orden.setResponsable(operador);
        ordenRepository.save(orden);

        // Si tenía incidencias abiertas, la entrega las da por resueltas (se conserva el historial)
        if (veniaConIncidencia) {
            cerrarIncidenciasDeOrden(orden, operador, ahora);
        }

        registrarBitacora(orden.getPedido(), operador, "PRODUCCION_LISTO",
                "Pedido " + orden.getPedido().getFolio() + " surtido y entregado por Producción", ahora);
    }

    // FA-001: faltante físico o mercancía dañada
    @Transactional
    public void reportarIncidencia(Long idOrden, String motivo, String nombreUsuario) {
        Usuario operador = obtenerOperadorProduccion(nombreUsuario);
        String motivoLimpio = motivo == null ? "" : motivo.trim();
        if (motivoLimpio.isEmpty()) {
            throw new IncidenciaInvalidaException(MSG_MOTIVO_OBLIGATORIO);
        }
        if (motivoLimpio.length() > MAX_MOTIVO) {
            throw new IncidenciaInvalidaException("El motivo no puede exceder " + MAX_MOTIVO + " caracteres");
        }

        OrdenPreparacion orden = ordenRepository.buscarParaActualizar(idOrden)
                .orElseThrow(TicketNoDisponibleException::new);
        if (orden.getEstado() == EstadoOrden.ENTREGADA) {
            throw new TicketNoDisponibleException();
        }

        LocalDateTime ahora = LocalDateTime.now();
        orden.setEstado(EstadoOrden.CON_INCIDENCIA);
        orden.setResponsable(operador);
        ordenRepository.save(orden);

        IncidenciaProduccion incidencia = new IncidenciaProduccion();
        incidencia.setOrden(orden);
        incidencia.setUsuario(operador);
        incidencia.setMotivo(motivoLimpio);
        incidencia.setFecha(ahora);
        incidenciaRepository.save(incidencia);

        String folio = orden.getPedido().getFolio();
        registrarBitacora(orden.getPedido(), operador, "INCIDENCIA_PRODUCCION",
                "Incidencia en pedido " + folio + ": " + motivoLimpio, ahora);

        notificarIncidencia(folio, operador.getNombreCompleto());
    }

    // ------------------------------------------------------------------
    // Alertas para Administración y Vitrina (CU-18 FA-001)
    // ------------------------------------------------------------------

    @Transactional(readOnly = true)
    public long contarIncidenciasAbiertas() {
        return incidenciaRepository.countByAtendidaFalse();
    }

    @Transactional(readOnly = true)
    public List<IncidenciaAbierta> listarIncidenciasAbiertas(String nombreUsuario) {
        obtenerAlertable(nombreUsuario);
        return incidenciaRepository.findByAtendidaFalseOrderByFechaDesc().stream()
                .map(i -> new IncidenciaAbierta(
                        i.getId(), i.getOrden().getPedido().getFolio(), resumenProductos(i.getOrden().getPedido()),
                        i.getMotivo(), i.getUsuario().getNombreCompleto(), i.getFecha()))
                .toList();
    }

    /** Administración o Vitrina da por atendida la incidencia; si ya no hay otras, el ticket vuelve a "Pendiente". */
    @Transactional
    public void atenderIncidencia(Long idIncidencia, String nombreUsuario) {
        Usuario usuario = obtenerAlertable(nombreUsuario);
        IncidenciaProduccion incidencia = incidenciaRepository.findById(idIncidencia)
                .orElseThrow(() -> new IllegalArgumentException(MSG_SEGURIDAD));
        if (incidencia.isAtendida()) {
            return;
        }
        LocalDateTime ahora = LocalDateTime.now();
        incidencia.setAtendida(true);
        incidencia.setUsuarioAtencion(usuario);
        incidencia.setFechaAtencion(ahora);
        incidenciaRepository.save(incidencia);

        OrdenPreparacion orden = ordenRepository.buscarParaActualizar(incidencia.getOrden().getId())
                .orElseThrow(TicketNoDisponibleException::new);
        boolean quedanAbiertas = incidenciaRepository.findByAtendidaFalseOrderByFechaDesc().stream()
                .anyMatch(i -> i.getOrden().getId().equals(orden.getId()));
        if (!quedanAbiertas && orden.getEstado() == EstadoOrden.CON_INCIDENCIA) {
            orden.setEstado(EstadoOrden.PENDIENTE);
            ordenRepository.save(orden);
        }
        registrarBitacora(orden.getPedido(), usuario, "INCIDENCIA_ATENDIDA",
                "Incidencia del pedido " + orden.getPedido().getFolio() + " atendida", ahora);
    }

    // ------------------------------------------------------------------
    // Internos
    // ------------------------------------------------------------------

    private DetalleTicket aDetalle(OrdenPreparacion orden) {
        Pedido p = orden.getPedido();
        List<LineaSurtido> lineas = p.getDetalles().stream()
                .map(d -> new LineaSurtido(
                        d.getProducto().getCodigo(), d.getProducto().getNombre(), d.getCantidad(),
                        d.getProducto().getPresentacion()))
                .toList();
        String motivo = null;
        if (orden.getEstado() == EstadoOrden.CON_INCIDENCIA) {
            motivo = incidenciaRepository.findByAtendidaFalseOrderByFechaDesc().stream()
                    .filter(i -> i.getOrden().getId().equals(orden.getId()))
                    .map(IncidenciaProduccion::getMotivo)
                    .findFirst()
                    .orElse(null);
        }
        return new DetalleTicket(
                orden.getId(), p.getFolio(), p.getFechaPago(), p.getModalidad(), p.getClienteNombre(),
                p.getModalidad() == ModalidadPedido.ENVIO ? p.getClienteDireccion() : null,
                orden.getEstado(), motivo, lineas);
    }

    private String resumenProductos(Pedido pedido) {
        return pedido.getDetalles().stream()
                .map((DetallePedido d) -> d.getProducto().getNombre())
                .limit(3)
                .reduce((a, b) -> a + ", " + b)
                .orElse("-");
    }

    private void cerrarIncidenciasDeOrden(OrdenPreparacion orden, Usuario usuario, LocalDateTime ahora) {
        for (IncidenciaProduccion i : incidenciaRepository.findByAtendidaFalseOrderByFechaDesc()) {
            if (i.getOrden().getId().equals(orden.getId())) {
                i.setAtendida(true);
                i.setUsuarioAtencion(usuario);
                i.setFechaAtencion(ahora);
                incidenciaRepository.save(i);
            }
        }
    }

    // La alerta sale hasta que la transacción se confirmó (no se avisa de algo que se pudo revertir)
    private void notificarIncidencia(String folio, String reportadoPor) {
        String mensaje = "Producción reportó una incidencia en el pedido " + folio + " (" + reportadoPor + ")";
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    IncidenciaBroadcaster.emitir(mensaje);
                }
            });
        } else {
            IncidenciaBroadcaster.emitir(mensaje);
        }
    }

    // RNF-06 / RNF-09: quién, qué y cuándo, ligado al folio del pedido
    private void registrarBitacora(Pedido pedido, Usuario usuario, String accion, String detalle, LocalDateTime fecha) {
        BitacoraPedido registro = new BitacoraPedido();
        registro.setPedido(pedido);
        registro.setUsuario(usuario);
        registro.setAccion(accion);
        registro.setDetalle(detalle.length() > 1000 ? detalle.substring(0, 997) + "..." : detalle);
        registro.setFecha(fecha);
        bitacoraRepository.save(registro);
    }

    // Precondición: sesión iniciada con rol Producción o Administrador activo (CU-01)
    private Usuario obtenerOperadorProduccion(String nombreUsuario) {
        return obtenerConRol(nombreUsuario, Rol.PRODUCCION, Rol.ADMIN);
    }

    // Administración y Vitrina reciben las alertas de incidencias
    private Usuario obtenerAlertable(String nombreUsuario) {
        return obtenerConRol(nombreUsuario, Rol.ADMIN, Rol.VENDEDOR_VITRINA);
    }

    private Usuario obtenerConRol(String nombreUsuario, Rol... permitidos) {
        if (nombreUsuario == null || nombreUsuario.isBlank()) {
            throw new IllegalArgumentException(MSG_SEGURIDAD);
        }
        Usuario usuario = usuarioRepository.findByNombreUsuario(nombreUsuario)
                .orElseThrow(() -> new IllegalArgumentException(MSG_SEGURIDAD));
        if (!Boolean.TRUE.equals(usuario.getActivo()) || !List.of(permitidos).contains(usuario.getRol())) {
            throw new IllegalArgumentException(MSG_SEGURIDAD);
        }
        return usuario;
    }
}
