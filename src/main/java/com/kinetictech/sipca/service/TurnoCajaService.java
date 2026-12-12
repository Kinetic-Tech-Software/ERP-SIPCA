package com.kinetictech.sipca.service;

import com.kinetictech.sipca.model.EstadoTurno;
import com.kinetictech.sipca.model.Rol;
import com.kinetictech.sipca.model.TurnoCaja;
import com.kinetictech.sipca.model.Usuario;
import com.kinetictech.sipca.repository.TurnoCajaRepository;
import com.kinetictech.sipca.repository.UsuarioRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * MO_03 - Gestión de Caja y Finanzas.
 * CU-13: Abrir Turno de Caja (RF-19, RNF-09, RNF-10).
 */
@Service
public class TurnoCajaService {

    public static final String MSG_FONDO_INVALIDO =
            "El fondo inicial debe ser una cantidad numérica mayor o igual a $0.00";
    public static final String MSG_TURNO_ACTIVO = "Ya cuenta con un turno de caja activo";

    private static final String MSG_SEGURIDAD = "No se puede realizar esta acción por seguridad";
    private static final BigDecimal MAX_FONDO = new BigDecimal("9999999999.99");

    private final TurnoCajaRepository turnoRepository;
    private final UsuarioRepository usuarioRepository;

    public TurnoCajaService(TurnoCajaRepository turnoRepository, UsuarioRepository usuarioRepository) {
        this.turnoRepository = turnoRepository;
        this.usuarioRepository = usuarioRepository;
    }

    /** Datos del turno para mostrar en pantalla (sin entidades perezosas). */
    public record TurnoInfo(Long id, Long idCajero, String cajero, BigDecimal fondoInicial,
                            LocalDateTime fechaApertura) {
    }

    /** FA-001: el monto capturado no es válido; la vista conserva el formulario para corregir. */
    public static class FondoInvalidoException extends IllegalArgumentException {
        public FondoInvalidoException(String mensaje) {
            super(mensaje);
        }
    }

    /** FA-002: el cajero ya tiene un turno abierto; la vista lo redirige a la bandeja de cobros. */
    public static class TurnoActivoException extends IllegalStateException {
        public TurnoActivoException() {
            super(MSG_TURNO_ACTIVO);
        }
    }

    // Turno abierto (pendiente de cierre) del cajero, si existe
    @Transactional(readOnly = true)
    public Optional<TurnoInfo> buscarTurnoActivo(String nombreUsuario) {
        Usuario cajero = obtenerCajero(nombreUsuario);
        return turnoRepository.findFirstByUsuario_IdAndEstado(cajero.getId(), EstadoTurno.ABIERTO)
                .map(this::aInfo);
    }

    // CU-13 pasos 2 a 5: verifica turno previo, valida el fondo y registra la apertura
    @Transactional
    public TurnoInfo abrirTurno(BigDecimal fondoInicial, String nombreUsuario) {
        Usuario cajero = obtenerCajero(nombreUsuario);

        // Paso 2 / FA-002: no puede existir un turno activo pendiente de cierre
        if (turnoRepository.findFirstByUsuario_IdAndEstado(cajero.getId(), EstadoTurno.ABIERTO).isPresent()) {
            throw new TurnoActivoException();
        }

        // Paso 4 / FA-001: valor numérico mayor o igual a $0.00
        if (fondoInicial == null || fondoInicial.signum() < 0) {
            throw new FondoInvalidoException(MSG_FONDO_INVALIDO);
        }
        BigDecimal fondo = fondoInicial.setScale(2, RoundingMode.HALF_UP);
        if (fondo.compareTo(MAX_FONDO) > 0) {
            throw new FondoInvalidoException("El fondo inicial excede el máximo permitido.");
        }

        // Paso 5: fecha, hora exacta e ID del cajero
        TurnoCaja turno = new TurnoCaja();
        turno.setUsuario(cajero);
        turno.setFondoInicial(fondo);
        turno.setEstado(EstadoTurno.ABIERTO);
        turno.setFechaApertura(LocalDateTime.now());
        try {
            return aInfo(turnoRepository.saveAndFlush(turno));
        } catch (DataIntegrityViolationException ex) {
            // Doble clic o apertura simultánea: el índice único detectó otro turno abierto
            throw new TurnoActivoException();
        }
    }

    private TurnoInfo aInfo(TurnoCaja t) {
        return new TurnoInfo(t.getId(), t.getUsuario().getId(), t.getUsuario().getNombreCompleto(),
                t.getFondoInicial(), t.getFechaApertura());
    }

    // Precondición: sesión iniciada con rol Cajero activo (CU-01)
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
