package com.kinetictech.sipca.service;

import com.kinetictech.sipca.model.BitacoraPedido;
import com.kinetictech.sipca.model.EstadoPedido;
import com.kinetictech.sipca.model.EstadoTurno;
import com.kinetictech.sipca.model.MetodoPago;
import com.kinetictech.sipca.model.Pedido;
import com.kinetictech.sipca.model.Rol;
import com.kinetictech.sipca.model.TurnoCaja;
import com.kinetictech.sipca.model.Usuario;
import com.kinetictech.sipca.repository.BitacoraPedidoRepository;
import com.kinetictech.sipca.repository.PagoRepository;
import com.kinetictech.sipca.repository.PedidoRepository;
import com.kinetictech.sipca.repository.TicketRepository;
import com.kinetictech.sipca.repository.TurnoCajaRepository;
import com.kinetictech.sipca.repository.UsuarioRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * MO_03 - Gestión de Caja y Finanzas.
 * CU-16: Corte de Caja (RF-20, RNF-09, RNF-10).
 */
@Service
public class CorteCajaService {

    public static final String MSG_SIN_TURNO = "No tiene un turno de caja abierto";

    private static final String MSG_SEGURIDAD = "No se puede realizar esta acción por seguridad";
    private static final BigDecimal MAX_MONTO = new BigDecimal("9999999999.99");

    private final TurnoCajaRepository turnoRepository;
    private final PagoRepository pagoRepository;
    private final TicketRepository ticketRepository;
    private final PedidoRepository pedidoRepository;
    private final BitacoraPedidoRepository bitacoraRepository;
    private final UsuarioRepository usuarioRepository;

    private final String negocioNombre;
    private final String negocioRfc;
    private final String negocioDireccion;

    public CorteCajaService(
            TurnoCajaRepository turnoRepository,
            PagoRepository pagoRepository,
            TicketRepository ticketRepository,
            PedidoRepository pedidoRepository,
            BitacoraPedidoRepository bitacoraRepository,
            UsuarioRepository usuarioRepository,
            @Value("${sipca.negocio.nombre:SIPCA}") String negocioNombre,
            @Value("${sipca.negocio.rfc:}") String negocioRfc,
            @Value("${sipca.negocio.direccion:Chilpancingo de los Bravo, Guerrero}") String negocioDireccion) {
        this.turnoRepository = turnoRepository;
        this.pagoRepository = pagoRepository;
        this.ticketRepository = ticketRepository;
        this.pedidoRepository = pedidoRepository;
        this.bitacoraRepository = bitacoraRepository;
        this.usuarioRepository = usuarioRepository;
        this.negocioNombre = negocioNombre;
        this.negocioRfc = negocioRfc;
        this.negocioDireccion = negocioDireccion;
    }

    /**
     * Corte de Caja (Reporte de Turno). Con el turno abierto es el cálculo en vivo; al cerrar es
     * el cuadre guardado (cierre, efectivo contado y diferencia ya con valor).
     */
    public record ReporteTurno(
            Long idTurno, String negocio, String rfc, String direccionNegocio, String cajero,
            LocalDateTime apertura, LocalDateTime cierre, BigDecimal fondoInicial,
            BigDecimal ventasEfectivo, BigDecimal ventasTarjeta, BigDecimal ventasTransferencia,
            BigDecimal totalVentas, long numeroVentas, BigDecimal retirosDevoluciones,
            BigDecimal efectivoEsperado, BigDecimal efectivoContado, BigDecimal diferencia) {
    }

    /** El efectivo contado capturado no es válido; la vista conserva el formulario. */
    public static class CorteInvalidoException extends IllegalArgumentException {
        public CorteInvalidoException(String mensaje) {
            super(mensaje);
        }
    }

    /** El cajero no tiene un turno abierto (por ejemplo, ya lo cerró en otra pestaña). */
    public static class SinTurnoException extends IllegalStateException {
        public SinTurnoException() {
            super(MSG_SIN_TURNO);
        }
    }

    // Paso 2: consolida las transacciones del turno abierto
    @Transactional(readOnly = true)
    public ReporteTurno consultarResumen(String nombreUsuario) {
        Usuario cajero = obtenerCajero(nombreUsuario);
        TurnoCaja turno = turnoRepository.findFirstByUsuario_IdAndEstado(cajero.getId(), EstadoTurno.ABIERTO)
                .orElseThrow(SinTurnoException::new);
        return calcular(turno);
    }

    /**
     * Pasos 5 y 6: registra la hora de cierre, guarda el cuadre y bloquea los cobros del turno.
     * {@code efectivoContado} es opcional: es el conteo físico del cajero para calcular el
     * faltante o sobrante.
     */
    @Transactional
    public ReporteTurno cerrarTurno(BigDecimal efectivoContado, String nombreUsuario) {
        Usuario cajero = obtenerCajero(nombreUsuario);
        // El turno se bloquea: un cobro en curso termina antes del cierre y después ya no puede entrar
        TurnoCaja turno = turnoRepository.buscarParaActualizar(cajero.getId(), EstadoTurno.ABIERTO)
                .orElseThrow(SinTurnoException::new);

        BigDecimal contado = null;
        if (efectivoContado != null) {
            if (efectivoContado.signum() < 0) {
                throw new CorteInvalidoException("El efectivo contado debe ser una cantidad mayor o igual a $0.00");
            }
            contado = efectivoContado.setScale(2, RoundingMode.HALF_UP);
            if (contado.compareTo(MAX_MONTO) > 0) {
                throw new CorteInvalidoException("El efectivo contado excede el máximo permitido.");
            }
        }

        LocalDateTime ahora = LocalDateTime.now();

        // Pedidos que el cajero dejó abiertos para cobro vuelven a la bandeja
        for (Pedido pedido : pedidoRepository.findByEstadoAndUsuarioCobro_Id(EstadoPedido.EN_COBRO, cajero.getId())) {
            pedido.setEstado(EstadoPedido.PENDIENTE_COBRO);
            pedido.setUsuarioCobro(null);
            pedidoRepository.save(pedido);
            BitacoraPedido registro = new BitacoraPedido();
            registro.setPedido(pedido);
            registro.setUsuario(cajero);
            registro.setAccion("LIBERACION_COBRO");
            registro.setDetalle("Pedido " + pedido.getFolio() + " regresó a la bandeja por cierre del turno " + turno.getId());
            registro.setFecha(ahora);
            bitacoraRepository.save(registro);
        }

        ReporteTurno enVivo = calcular(turno);
        turno.setTotalEfectivo(enVivo.ventasEfectivo());
        turno.setTotalTarjeta(enVivo.ventasTarjeta());
        turno.setTotalTransferencia(enVivo.ventasTransferencia());
        turno.setRetirosDevoluciones(enVivo.retirosDevoluciones());
        turno.setEfectivoEsperado(enVivo.efectivoEsperado());
        turno.setEfectivoContado(contado);
        turno.setDiferencia(contado != null ? contado.subtract(enVivo.efectivoEsperado()) : null);
        turno.setEstado(EstadoTurno.CERRADO);
        turno.setFechaCierre(ahora);
        turnoRepository.saveAndFlush(turno);

        return calcular(turno);
    }

    /**
     * CU-19: reporte de un turno ya cerrado, en modo de solo lectura. La autorización del rol
     * (Administrador o Contador) la valida HistorialService.
     */
    @Transactional(readOnly = true)
    public ReporteTurno consultarTurnoCerrado(Long idTurno) {
        TurnoCaja turno = turnoRepository.findById(idTurno)
                .filter(t -> t.getEstado() == EstadoTurno.CERRADO)
                .orElseThrow(() -> new IllegalArgumentException(MSG_SEGURIDAD));
        return calcular(turno);
    }

    // Arma el reporte: turno cerrado = cuadre guardado; turno abierto = cálculo en vivo
    private ReporteTurno calcular(TurnoCaja turno) {
        long ventas = ticketRepository.countByTurno_Id(turno.getId());

        BigDecimal efectivo;
        BigDecimal tarjeta;
        BigDecimal transferencia;
        BigDecimal retiros;
        BigDecimal esperado;
        if (turno.getEstado() == EstadoTurno.CERRADO && turno.getEfectivoEsperado() != null) {
            efectivo = turno.getTotalEfectivo();
            tarjeta = turno.getTotalTarjeta();
            transferencia = turno.getTotalTransferencia();
            retiros = turno.getRetirosDevoluciones();
            esperado = turno.getEfectivoEsperado();
        } else {
            Map<MetodoPago, BigDecimal> totales = new EnumMap<>(MetodoPago.class);
            for (Object[] fila : pagoRepository.totalesPorMetodo(turno.getId())) {
                totales.put((MetodoPago) fila[0], (BigDecimal) fila[1]);
            }
            efectivo = totales.getOrDefault(MetodoPago.EFECTIVO, BigDecimal.ZERO);
            tarjeta = totales.getOrDefault(MetodoPago.TARJETA, BigDecimal.ZERO);
            transferencia = totales.getOrDefault(MetodoPago.TRANSFERENCIA, BigDecimal.ZERO);
            // Aún no existe un caso de uso que registre retiros o devoluciones de caja en el MVP
            retiros = BigDecimal.ZERO;
            esperado = turno.getFondoInicial().add(efectivo).subtract(retiros);
        }
        BigDecimal totalVentas = efectivo.add(tarjeta).add(transferencia);

        return new ReporteTurno(
                turno.getId(), negocioNombre, negocioRfc, negocioDireccion,
                turno.getUsuario().getNombreCompleto(), turno.getFechaApertura(), turno.getFechaCierre(),
                turno.getFondoInicial(), escala(efectivo), escala(tarjeta), escala(transferencia),
                escala(totalVentas), ventas, escala(retiros), escala(esperado),
                turno.getEfectivoContado(), turno.getDiferencia());
    }

    private BigDecimal escala(BigDecimal valor) {
        return valor.setScale(2, RoundingMode.HALF_UP);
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
}
