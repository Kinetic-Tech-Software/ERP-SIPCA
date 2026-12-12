package com.kinetictech.sipca.service;

import com.kinetictech.sipca.model.AccionProducto;
import com.kinetictech.sipca.model.BitacoraProducto;
import com.kinetictech.sipca.model.DetalleEntradaAlmacen;
import com.kinetictech.sipca.model.EntradaAlmacen;
import com.kinetictech.sipca.model.Existencia;
import com.kinetictech.sipca.model.Producto;
import com.kinetictech.sipca.model.Rol;
import com.kinetictech.sipca.model.Usuario;
import com.kinetictech.sipca.repository.BitacoraProductoRepository;
import com.kinetictech.sipca.repository.EntradaAlmacenRepository;
import com.kinetictech.sipca.repository.ExistenciaRepository;
import com.kinetictech.sipca.repository.ProductoRepository;
import com.kinetictech.sipca.repository.UsuarioRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * MO_04 - Gestión de Inventario y Almacén.
 * CU-10: Registrar Entrada de Almacén (RF-27, RF-28, RNF-11, RNF-15).
 */
@Service
public class EntradaAlmacenService {

    public static final String MSG_CANTIDADES_INVALIDAS =
            "Las cantidades recibidas deben ser mayores a cero y los costos válidos";

    private static final String MSG_SEGURIDAD = "No se puede realizar esta acción por seguridad";

    private static final BigDecimal MAX_CANTIDAD = new BigDecimal("999999999.999");
    private static final BigDecimal MAX_COSTO = new BigDecimal("9999999999.99");
    private static final BigDecimal MAX_TOTAL = new BigDecimal("999999999999.99");

    private final EntradaAlmacenRepository entradaRepository;
    private final ProductoRepository productoRepository;
    private final ExistenciaRepository existenciaRepository;
    private final BitacoraProductoRepository bitacoraRepository;
    private final UsuarioRepository usuarioRepository;

    @PersistenceContext
    private EntityManager entityManager;

    public EntradaAlmacenService(
            EntradaAlmacenRepository entradaRepository,
            ProductoRepository productoRepository,
            ExistenciaRepository existenciaRepository,
            BitacoraProductoRepository bitacoraRepository,
            UsuarioRepository usuarioRepository) {
        this.entradaRepository = entradaRepository;
        this.productoRepository = productoRepository;
        this.existenciaRepository = existenciaRepository;
        this.bitacoraRepository = bitacoraRepository;
        this.usuarioRepository = usuarioRepository;
    }

    /** Partida capturada por el usuario (CU-10 paso 3). */
    public record LineaEntrada(Long idProducto, BigDecimal cantidad, BigDecimal costoUnitario) {
    }

    /** Partida ya procesada, para el comprobante de éxito (CU-10 paso 6). */
    public record LineaComprobante(
            String codigo,
            String nombre,
            BigDecimal cantidad,
            BigDecimal costoUnitario,
            BigDecimal subtotal,
            BigDecimal existenciaResultante) {
    }

    /** Comprobante de la entrada registrada. */
    public record ComprobanteEntrada(
            String folio,
            String proveedor,
            String folioDocumento,
            LocalDate fechaRecepcion,
            String usuario,
            LocalDateTime fechaRegistro,
            BigDecimal total,
            List<LineaComprobante> lineas) {
    }

    /**
     * Error de validación (CU-10 FA-002). El formulario permanece abierto para que el
     * usuario corrija y confirme de nuevo (regreso al paso 3 del flujo básico).
     */
    public static class EntradaInvalidaException extends IllegalArgumentException {

        public EntradaInvalidaException(String mensaje) {
            super(mensaje);
        }
    }

    // Productos activos disponibles para recibir mercancía (precondición: dados de alta en catálogo)
    @Transactional(readOnly = true)
    public List<Producto> listarProductosRecibibles() {
        return productoRepository.findByActivoTrueOrderByNombreAsc();
    }

    // CU-10: registra la entrada, incrementa existencias, genera folio y audita cada movimiento
    @Transactional
    public ComprobanteEntrada registrarEntrada(
            String proveedor,
            String folioDocumento,
            LocalDate fechaRecepcion,
            List<LineaEntrada> lineas,
            String usuarioEnSesion) {

        Usuario admin = obtenerAdministrador(usuarioEnSesion);

        String proveedorLimpio = limpiarObligatorio(proveedor, "El nombre del proveedor es obligatorio.", 120);
        String documentoLimpio = limpiarObligatorio(
                folioDocumento, "El folio de factura/remisión es obligatorio.", 60);
        if (fechaRecepcion == null) {
            throw new EntradaInvalidaException("La fecha de recepción es obligatoria.");
        }
        if (fechaRecepcion.isAfter(LocalDate.now())) {
            throw new EntradaInvalidaException("La fecha de recepción no puede ser futura.");
        }
        if (lineas == null || lineas.isEmpty()) {
            throw new EntradaInvalidaException("Agregue al menos un producto a la entrada.");
        }

        // CU-10 paso 4: validar cantidades > 0 y costos válidos antes de tocar el inventario
        List<LineaEntrada> normalizadas = new ArrayList<>();
        Set<Long> yaIncluidos = new HashSet<>();
        for (LineaEntrada linea : lineas) {
            if (linea == null || linea.idProducto() == null
                    || linea.cantidad() == null || linea.costoUnitario() == null
                    || linea.cantidad().signum() <= 0 || linea.costoUnitario().signum() <= 0) {
                throw new EntradaInvalidaException(MSG_CANTIDADES_INVALIDAS);
            }
            BigDecimal cantidad = linea.cantidad().setScale(3, RoundingMode.HALF_UP);
            BigDecimal costo = linea.costoUnitario().setScale(2, RoundingMode.HALF_UP);
            if (cantidad.signum() <= 0 || costo.signum() <= 0
                    || cantidad.compareTo(MAX_CANTIDAD) > 0 || costo.compareTo(MAX_COSTO) > 0) {
                throw new EntradaInvalidaException(MSG_CANTIDADES_INVALIDAS);
            }
            if (!yaIncluidos.add(linea.idProducto())) {
                throw new EntradaInvalidaException(
                        "Un producto aparece más de una vez en la entrada; combine las partidas.");
            }
            normalizadas.add(new LineaEntrada(linea.idProducto(), cantidad, costo));
        }

        LocalDateTime ahora = LocalDateTime.now();
        EntradaAlmacen entrada = new EntradaAlmacen();
        entrada.setFolio(generarFolio());
        entrada.setProveedor(proveedorLimpio);
        entrada.setFolioDocumento(documentoLimpio);
        entrada.setFechaRecepcion(fechaRecepcion);
        entrada.setUsuario(admin);
        entrada.setFechaRegistro(ahora);

        BigDecimal total = BigDecimal.ZERO;
        List<LineaComprobante> comprobante = new ArrayList<>();
        List<Object[]> pendientesBitacora = new ArrayList<>();

        for (LineaEntrada linea : normalizadas) {
            Producto producto = productoRepository.findById(linea.idProducto())
                    .orElseThrow(() -> new EntradaInvalidaException("Un producto de la entrada ya no existe."));
            if (!Boolean.TRUE.equals(producto.getActivo())) {
                throw new EntradaInvalidaException(
                        "El producto " + producto.getCodigo() + " está inactivo y no puede recibir mercancía.");
            }

            BigDecimal subtotal = linea.cantidad().multiply(linea.costoUnitario())
                    .setScale(2, RoundingMode.HALF_UP);
            total = total.add(subtotal);
            if (total.compareTo(MAX_TOTAL) > 0) {
                throw new EntradaInvalidaException("El monto total de la entrada excede el máximo permitido.");
            }

            DetalleEntradaAlmacen detalle = new DetalleEntradaAlmacen();
            detalle.setProducto(producto);
            detalle.setCantidad(linea.cantidad());
            detalle.setCostoUnitario(linea.costoUnitario());
            detalle.setSubtotal(subtotal);
            entrada.agregarDetalle(detalle);

            // RNF-15: el stock se incrementa automáticamente y solo por una entrada de almacén
            Existencia existencia = existenciaRepository.buscarParaActualizar(producto.getId())
                    .orElseGet(() -> {
                        Existencia nueva = new Existencia();
                        nueva.setProducto(producto);
                        nueva.setCantidad(BigDecimal.ZERO);
                        nueva.setStockMinimo(BigDecimal.ZERO);
                        return nueva;
                    });
            BigDecimal nuevaCantidad = existencia.getCantidad().add(linea.cantidad());
            if (nuevaCantidad.compareTo(MAX_CANTIDAD) > 0) {
                throw new EntradaInvalidaException(
                        "La existencia de " + producto.getCodigo() + " excedería el máximo permitido.");
            }
            existencia.setCantidad(nuevaCantidad);
            existencia.setActualizado(ahora);
            existenciaRepository.save(existencia);

            comprobante.add(new LineaComprobante(
                    producto.getCodigo(), producto.getNombre(), linea.cantidad(),
                    linea.costoUnitario(), subtotal, nuevaCantidad));
            pendientesBitacora.add(new Object[] {producto, linea, nuevaCantidad});
        }

        entrada.setTotal(total);
        EntradaAlmacen guardada = entradaRepository.save(entrada);

        // Auditoría del movimiento (AT-06): usuario, fecha y detalle por producto
        for (Object[] p : pendientesBitacora) {
            Producto producto = (Producto) p[0];
            LineaEntrada linea = (LineaEntrada) p[1];
            BigDecimal nuevaCantidad = (BigDecimal) p[2];
            registrarBitacora(producto, admin,
                    "Entrada " + guardada.getFolio()
                            + " | proveedor: " + proveedorLimpio
                            + " | doc: " + documentoLimpio
                            + " | cantidad: +" + linea.cantidad().stripTrailingZeros().toPlainString()
                            + " | costo unit.: " + linea.costoUnitario().toPlainString()
                            + " | existencia resultante: " + nuevaCantidad.stripTrailingZeros().toPlainString(),
                    ahora);
        }

        return new ComprobanteEntrada(
                guardada.getFolio(), proveedorLimpio, documentoLimpio, fechaRecepcion,
                admin.getNombreUsuario(), ahora, total, comprobante);
    }

    private String generarFolio() {
        Number siguiente = (Number) entityManager
                .createNativeQuery("select nextval('seq_folio_entrada_almacen')")
                .getSingleResult();
        return String.format("ENT-%06d", siguiente.longValue());
    }

    // Precondición de CU-10: sesión iniciada con rol Administrador activo
    private Usuario obtenerAdministrador(String nombreUsuario) {
        if (nombreUsuario == null || nombreUsuario.isBlank()) {
            throw new IllegalArgumentException(MSG_SEGURIDAD);
        }
        Usuario usuario = usuarioRepository.findByNombreUsuario(nombreUsuario)
                .orElseThrow(() -> new IllegalArgumentException(MSG_SEGURIDAD));
        if (usuario.getRol() != Rol.ADMIN || !Boolean.TRUE.equals(usuario.getActivo())) {
            throw new IllegalArgumentException(MSG_SEGURIDAD);
        }
        return usuario;
    }

    private void registrarBitacora(
            Producto producto, Usuario usuario, String detalle, LocalDateTime fecha) {
        BitacoraProducto registro = new BitacoraProducto();
        registro.setProducto(producto);
        registro.setUsuario(usuario);
        registro.setAccion(AccionProducto.ENTRADA);
        registro.setDetalle(detalle.length() > 1000 ? detalle.substring(0, 997) + "..." : detalle);
        registro.setFecha(fecha);
        bitacoraRepository.save(registro);
    }

    private String limpiarObligatorio(String valor, String mensajeVacio, int longitudMaxima) {
        if (valor == null || valor.isBlank()) {
            throw new EntradaInvalidaException(mensajeVacio);
        }
        String limpio = valor.trim();
        if (limpio.length() > longitudMaxima) {
            throw new EntradaInvalidaException("No puede exceder " + longitudMaxima + " caracteres.");
        }
        return limpio;
    }
}
