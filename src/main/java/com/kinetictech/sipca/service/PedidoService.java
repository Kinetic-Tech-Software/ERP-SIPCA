package com.kinetictech.sipca.service;

import com.kinetictech.sipca.model.BitacoraPedido;
import com.kinetictech.sipca.model.DetallePedido;
import com.kinetictech.sipca.model.EstadoPedido;
import com.kinetictech.sipca.model.Existencia;
import com.kinetictech.sipca.model.ModalidadPedido;
import com.kinetictech.sipca.model.Pedido;
import com.kinetictech.sipca.model.Producto;
import com.kinetictech.sipca.model.Rol;
import com.kinetictech.sipca.model.Usuario;
import com.kinetictech.sipca.repository.BitacoraPedidoRepository;
import com.kinetictech.sipca.repository.ExistenciaRepository;
import com.kinetictech.sipca.repository.PedidoRepository;
import com.kinetictech.sipca.repository.ProductoRepository;
import com.kinetictech.sipca.repository.UsuarioRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * MO_02 - Gestión de Ventas.
 * CU-11: Tomar Pedido (RF-07 a RF-11, RNF-04 a RNF-07).
 * CU-12: Modificar Pedido (RF-09 a RF-12, RNF-04 a RNF-07).
 */
@Service
public class PedidoService {

    public static final String MSG_PEDIDO_BLOQUEADO =
            "El pedido no puede modificarse porque ya está en proceso de pago";

    private static final String MSG_SEGURIDAD = "No se puede realizar esta acción por seguridad";
    private static final BigDecimal MAX_CANTIDAD = new BigDecimal("999999999.999");
    private static final BigDecimal MAX_TOTAL = new BigDecimal("999999999999.99");

    private final PedidoRepository pedidoRepository;
    private final ProductoRepository productoRepository;
    private final ExistenciaRepository existenciaRepository;
    private final BitacoraPedidoRepository bitacoraRepository;
    private final UsuarioRepository usuarioRepository;

    @PersistenceContext
    private EntityManager entityManager;

    public PedidoService(
            PedidoRepository pedidoRepository,
            ProductoRepository productoRepository,
            ExistenciaRepository existenciaRepository,
            BitacoraPedidoRepository bitacoraRepository,
            UsuarioRepository usuarioRepository) {
        this.pedidoRepository = pedidoRepository;
        this.productoRepository = productoRepository;
        this.existenciaRepository = existenciaRepository;
        this.bitacoraRepository = bitacoraRepository;
        this.usuarioRepository = usuarioRepository;
    }

    // ------------------------------------------------------------------
    // Tipos de datos que viajan entre servicio y vista
    // ------------------------------------------------------------------

    /** Partida solicitada: producto y cantidad. */
    public record LineaPedido(Long idProducto, BigDecimal cantidad) {
    }

    public record ProductoVendible(
            Long id, String codigo, String nombre, String presentacion,
            BigDecimal precio, BigDecimal pesoKg, BigDecimal existencia) {
    }

    public record LineaPedidoDetalle(
            Long idProducto, String codigo, String nombre, BigDecimal cantidad,
            BigDecimal precioUnitario, BigDecimal pesoUnitarioKg, BigDecimal subtotal) {
    }

    public record PedidoDetalle(
            Long id, String folio, EstadoPedido estado, ModalidadPedido modalidad,
            String clienteNombre, String clienteTelefono, String clienteDireccion,
            List<LineaPedidoDetalle> lineas) {
    }

    public record PedidoResumen(
            Long id, String folio, LocalDateTime fecha, ModalidadPedido modalidad, String cliente,
            BigDecimal pesoTotalKg, BigDecimal total, EstadoPedido estado, String vendedor) {
    }

    public record ResultadoPedido(
            String folio, EstadoPedido estado, BigDecimal pesoTotalKg, BigDecimal total, int partidas) {
    }

    /** Error de validación de captura (CU-11 / CU-12): la vista mantiene el formulario abierto. */
    public static class PedidoInvalidoException extends IllegalArgumentException {
        public PedidoInvalidoException(String mensaje) {
            super(mensaje);
        }
    }

    /** CU-11 FA-001 / CU-12 FA-002: indica el producto afectado y la existencia máxima disponible. */
    public static class StockInsuficienteException extends PedidoInvalidoException {

        private final Long idProducto;
        private final BigDecimal disponible;

        public StockInsuficienteException(Long idProducto, String codigo, String nombre, BigDecimal disponible) {
            super("Stock insuficiente para " + codigo + " · " + nombre
                    + ". Existencia física máxima disponible en almacén: "
                    + disponible.stripTrailingZeros().toPlainString());
            this.idProducto = idProducto;
            this.disponible = disponible;
        }

        public Long getIdProducto() {
            return idProducto;
        }

        public BigDecimal getDisponible() {
            return disponible;
        }
    }

    /** CU-12 FA-001: el pedido ya fue tomado por Caja o está pagado. */
    public static class PedidoBloqueadoException extends IllegalStateException {
        public PedidoBloqueadoException() {
            super(MSG_PEDIDO_BLOQUEADO);
        }
    }

    // ------------------------------------------------------------------
    // Consultas
    // ------------------------------------------------------------------

    // CU-11 paso 2: catálogo en tiempo real de productos activos con stock disponible
    @Transactional(readOnly = true)
    public List<ProductoVendible> listarProductosVendibles() {
        return productoRepository.findByActivoTrueOrderByNombreAsc().stream()
                .filter(p -> p.getStockActual().signum() > 0)
                .map(p -> new ProductoVendible(
                        p.getId(), p.getCodigo(), p.getNombre(), p.getPresentacion(),
                        p.getPrecioVenta(),
                        p.getPesoKg() != null ? p.getPesoKg() : BigDecimal.ZERO,
                        p.getStockActual()))
                .toList();
    }

    // CU-12 paso 1: listado de pedidos del día (con filtro opcional de estado)
    @Transactional(readOnly = true)
    public List<PedidoResumen> listarPedidos(LocalDate fecha, EstadoPedido estado) {
        LocalDate dia = fecha != null ? fecha : LocalDate.now();
        return pedidoRepository.buscarPorRango(dia.atStartOfDay(), dia.plusDays(1).atStartOfDay()).stream()
                .filter(p -> estado == null || p.getEstado() == estado)
                .map(p -> new PedidoResumen(
                        p.getId(), p.getFolio(), p.getFechaCreacion(), p.getModalidad(),
                        p.getClienteNombre(), p.getPesoTotalKg(), p.getTotal(), p.getEstado(),
                        p.getUsuario().getNombreCompleto()))
                .toList();
    }

    // CU-14: bandeja de Caja con todos los pedidos pendientes de cobro
    @Transactional(readOnly = true)
    public List<PedidoResumen> listarPendientesDeCobro() {
        return pedidoRepository.findByEstadoOrderByFechaCreacionAsc(EstadoPedido.PENDIENTE_COBRO).stream()
                .map(p -> new PedidoResumen(
                        p.getId(), p.getFolio(), p.getFechaCreacion(), p.getModalidad(),
                        p.getClienteNombre(), p.getPesoTotalKg(), p.getTotal(), p.getEstado(),
                        p.getUsuario().getNombreCompleto()))
                .toList();
    }

    // CU-12 paso 2: carga del pedido para edición; verifica que no esté bloqueado por Caja
    @Transactional(readOnly = true)
    public PedidoDetalle cargarPedidoParaEditar(Long idPedido) {
        Pedido pedido = pedidoRepository.findById(idPedido)
                .orElseThrow(() -> new IllegalArgumentException("El pedido seleccionado no existe."));
        if (pedido.getEstado() != EstadoPedido.PENDIENTE_COBRO) {
            throw new PedidoBloqueadoException();
        }
        List<LineaPedidoDetalle> lineas = pedido.getDetalles().stream()
                .map(d -> new LineaPedidoDetalle(
                        d.getProducto().getId(), d.getProducto().getCodigo(), d.getProducto().getNombre(),
                        d.getCantidad(), d.getPrecioUnitario(),
                        d.getProducto().getPesoKg() != null ? d.getProducto().getPesoKg() : BigDecimal.ZERO,
                        d.getSubtotal()))
                .toList();
        return new PedidoDetalle(
                pedido.getId(), pedido.getFolio(), pedido.getEstado(), pedido.getModalidad(),
                pedido.getClienteNombre(), pedido.getClienteTelefono(), pedido.getClienteDireccion(), lineas);
    }

    // ------------------------------------------------------------------
    // CU-11: Tomar Pedido
    // ------------------------------------------------------------------

    @Transactional
    public ResultadoPedido tomarPedido(
            ModalidadPedido modalidad,
            String clienteNombre,
            String clienteTelefono,
            String clienteDireccion,
            List<LineaPedido> lineas,
            String usuarioEnSesion) {

        Usuario usuario = obtenerUsuarioAutorizado(usuarioEnSesion);
        Cliente cliente = validarCliente(modalidad, clienteNombre, clienteTelefono, clienteDireccion);
        List<LineaPedido> partidas = normalizarLineas(lineas);

        LocalDateTime ahora = LocalDateTime.now();
        Pedido pedido = new Pedido();
        pedido.setFolio(generarFolio());
        pedido.setEstado(EstadoPedido.PENDIENTE_COBRO); // CU-11 paso 7: se publica en la bandeja de Caja
        pedido.setUsuario(usuario);
        pedido.setFechaCreacion(ahora);
        aplicarEncabezado(pedido, modalidad, cliente);

        aplicarPartidas(pedido, partidas, new HashMap<>());

        Pedido guardado = pedidoRepository.save(pedido);
        registrarBitacora(guardado, usuario, "CREACION",
                "Pedido " + guardado.getFolio() + " | " + modalidad.getEtiqueta()
                        + " | partidas: " + guardado.getDetalles().size()
                        + " | peso: " + guardado.getPesoTotalKg().toPlainString() + " kg"
                        + " | total: " + guardado.getTotal().toPlainString(),
                ahora);

        return resultado(guardado);
    }

    // ------------------------------------------------------------------
    // CU-12: Modificar Pedido
    // ------------------------------------------------------------------

    @Transactional
    public ResultadoPedido modificarPedido(
            Long idPedido,
            ModalidadPedido modalidad,
            String clienteNombre,
            String clienteTelefono,
            String clienteDireccion,
            List<LineaPedido> lineas,
            String usuarioEnSesion) {

        Usuario usuario = obtenerUsuarioAutorizado(usuarioEnSesion);

        // Bloqueo de la fila: si Caja toma el pedido al mismo tiempo, uno de los dos espera
        Pedido pedido = pedidoRepository.buscarParaActualizar(idPedido)
                .orElseThrow(() -> new IllegalArgumentException("El pedido seleccionado no existe."));
        if (pedido.getEstado() != EstadoPedido.PENDIENTE_COBRO) {
            throw new PedidoBloqueadoException(); // FA-001
        }

        Cliente cliente = validarCliente(modalidad, clienteNombre, clienteTelefono, clienteDireccion);
        List<LineaPedido> partidas = normalizarLineas(lineas);

        // Los artículos que ya estaban conservan el precio con que se tomó el pedido
        Map<Long, BigDecimal> preciosPrevios = new HashMap<>();
        for (DetallePedido d : pedido.getDetalles()) {
            preciosPrevios.put(d.getProducto().getId(), d.getPrecioUnitario());
        }
        BigDecimal totalAnterior = pedido.getTotal();

        pedido.getDetalles().clear();
        entityManager.flush(); // elimina las partidas anteriores antes de insertar las nuevas
        aplicarEncabezado(pedido, modalidad, cliente);
        aplicarPartidas(pedido, partidas, preciosPrevios);

        LocalDateTime ahora = LocalDateTime.now();
        // CU-12 paso 6: se conserva el folio original y se registra el sello de auditoría
        pedido.setUsuarioModifico(usuario);
        pedido.setFechaModificacion(ahora);
        Pedido guardado = pedidoRepository.save(pedido);

        registrarBitacora(guardado, usuario, "MODIFICACION",
                "Pedido " + guardado.getFolio()
                        + " | total: " + totalAnterior.toPlainString() + " → " + guardado.getTotal().toPlainString()
                        + " | partidas: " + guardado.getDetalles().size()
                        + " | modalidad: " + modalidad.getEtiqueta(),
                ahora);

        return resultado(guardado);
    }

    // ------------------------------------------------------------------
    // Utilidades privadas
    // ------------------------------------------------------------------

    private record Cliente(String nombre, String telefono, String direccion) {
    }

    private ResultadoPedido resultado(Pedido p) {
        return new ResultadoPedido(p.getFolio(), p.getEstado(), p.getPesoTotalKg(), p.getTotal(), p.getDetalles().size());
    }

    private void aplicarEncabezado(Pedido pedido, ModalidadPedido modalidad, Cliente cliente) {
        pedido.setModalidad(modalidad);
        pedido.setClienteNombre(cliente.nombre());
        pedido.setClienteTelefono(cliente.telefono());
        pedido.setClienteDireccion(cliente.direccion());
    }

    /**
     * Valida de nuevo las existencias bajo bloqueo de filas (control de concurrencia), calcula
     * peso total, subtotales e importe y deja las partidas en el pedido.
     */
    private void aplicarPartidas(Pedido pedido, List<LineaPedido> partidas, Map<Long, BigDecimal> preciosPrevios) {
        // Se bloquea siempre en el mismo orden (por id de producto) para evitar interbloqueos
        List<LineaPedido> ordenadas = new ArrayList<>(partidas);
        ordenadas.sort(Comparator.comparing(LineaPedido::idProducto));

        Map<Long, DetallePedido> porProducto = new HashMap<>();
        BigDecimal peso = BigDecimal.ZERO;
        BigDecimal total = BigDecimal.ZERO;

        for (LineaPedido linea : ordenadas) {
            Producto producto = productoRepository.findById(linea.idProducto())
                    .orElseThrow(() -> new PedidoInvalidoException("Un producto del pedido ya no existe."));
            if (!Boolean.TRUE.equals(producto.getActivo())) {
                throw new PedidoInvalidoException(
                        "El producto " + producto.getCodigo() + " está inactivo y no puede venderse.");
            }

            BigDecimal disponible = existenciaRepository.buscarParaActualizar(producto.getId())
                    .map(Existencia::getCantidad)
                    .orElse(BigDecimal.ZERO);
            if (linea.cantidad().compareTo(disponible) > 0) {
                throw new StockInsuficienteException(
                        producto.getId(), producto.getCodigo(), producto.getNombre(), disponible.max(BigDecimal.ZERO));
            }

            BigDecimal precio = preciosPrevios.getOrDefault(producto.getId(), producto.getPrecioVenta());
            BigDecimal subtotal = linea.cantidad().multiply(precio).setScale(2, RoundingMode.HALF_UP);
            BigDecimal pesoLinea = producto.getPesoKg() != null
                    ? linea.cantidad().multiply(producto.getPesoKg()).setScale(3, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO;

            peso = peso.add(pesoLinea);
            total = total.add(subtotal);
            if (total.compareTo(MAX_TOTAL) > 0) {
                throw new PedidoInvalidoException("El importe del pedido excede el máximo permitido.");
            }

            DetallePedido detalle = new DetallePedido();
            detalle.setProducto(producto);
            detalle.setCantidad(linea.cantidad());
            detalle.setPrecioUnitario(precio);
            detalle.setPesoKg(pesoLinea);
            detalle.setSubtotal(subtotal);
            porProducto.put(producto.getId(), detalle);
        }

        // Las partidas se guardan en el orden en que las capturó el usuario
        for (LineaPedido linea : partidas) {
            pedido.agregarDetalle(porProducto.get(linea.idProducto()));
        }
        pedido.setPesoTotalKg(peso);
        pedido.setTotal(total);
    }

    private List<LineaPedido> normalizarLineas(List<LineaPedido> lineas) {
        if (lineas == null || lineas.isEmpty()) {
            throw new PedidoInvalidoException("Agregue al menos un producto al pedido.");
        }
        List<LineaPedido> resultado = new ArrayList<>();
        Set<Long> vistos = new HashSet<>();
        for (LineaPedido l : lineas) {
            if (l == null || l.idProducto() == null || l.cantidad() == null || l.cantidad().signum() <= 0) {
                throw new PedidoInvalidoException("Las cantidades solicitadas deben ser mayores a cero.");
            }
            BigDecimal cantidad = l.cantidad().setScale(3, RoundingMode.HALF_UP);
            if (cantidad.signum() <= 0 || cantidad.compareTo(MAX_CANTIDAD) > 0) {
                throw new PedidoInvalidoException("Las cantidades solicitadas deben ser mayores a cero.");
            }
            if (!vistos.add(l.idProducto())) {
                throw new PedidoInvalidoException("Un producto aparece más de una vez; combine las partidas.");
            }
            resultado.add(new LineaPedido(l.idProducto(), cantidad));
        }
        return resultado;
    }

    // Datos del cliente: obligatorios solo cuando la modalidad es envío (CU-11 paso 5)
    private Cliente validarCliente(ModalidadPedido modalidad, String nombre, String telefono, String direccion) {
        if (modalidad == null) {
            throw new PedidoInvalidoException("Seleccione la modalidad de entrega.");
        }
        String n = limpiar(nombre, 120, "El nombre del cliente");
        String t = limpiar(telefono, 20, "El teléfono");
        String d = limpiar(direccion, 255, "La dirección");
        if (modalidad == ModalidadPedido.ENVIO && (n == null || t == null || d == null)) {
            throw new PedidoInvalidoException(
                    "Para envío a domicilio capture nombre, teléfono y dirección del cliente.");
        }
        return new Cliente(n, t, d);
    }

    private String limpiar(String valor, int max, String campo) {
        if (valor == null || valor.isBlank()) {
            return null;
        }
        String limpio = valor.trim();
        if (limpio.length() > max) {
            throw new PedidoInvalidoException(campo + " no puede exceder " + max + " caracteres.");
        }
        return limpio;
    }

    private String generarFolio() {
        Number siguiente = (Number) entityManager
                .createNativeQuery("select nextval('seq_folio_pedido')")
                .getSingleResult();
        return String.format("PED-%06d", siguiente.longValue());
    }

    // Precondición: sesión iniciada con rol autorizado (Vitrina, Administrador o Contador en suplencia)
    private Usuario obtenerUsuarioAutorizado(String nombreUsuario) {
        if (nombreUsuario == null || nombreUsuario.isBlank()) {
            throw new IllegalArgumentException(MSG_SEGURIDAD);
        }
        Usuario usuario = usuarioRepository.findByNombreUsuario(nombreUsuario)
                .orElseThrow(() -> new IllegalArgumentException(MSG_SEGURIDAD));
        boolean rolValido = usuario.getRol() == Rol.ADMIN
                || usuario.getRol() == Rol.VENDEDOR_VITRINA
                || usuario.getRol() == Rol.CONTADOR;
        if (!rolValido || !Boolean.TRUE.equals(usuario.getActivo())) {
            throw new IllegalArgumentException(MSG_SEGURIDAD);
        }
        return usuario;
    }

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
