package com.kinetictech.sipca.service;

import com.kinetictech.sipca.model.AccionProducto;
import com.kinetictech.sipca.model.BitacoraProducto;
import com.kinetictech.sipca.model.Existencia;
import com.kinetictech.sipca.model.Producto;
import com.kinetictech.sipca.model.Rol;
import com.kinetictech.sipca.model.TipoProducto;
import com.kinetictech.sipca.model.Usuario;
import com.kinetictech.sipca.repository.BitacoraProductoRepository;
import com.kinetictech.sipca.repository.ExistenciaRepository;
import com.kinetictech.sipca.repository.ProductoRepository;
import com.kinetictech.sipca.repository.UsuarioRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * MO_04 - Gestión de Inventario y Almacén.
 * CU-07: Registrar Producto (RF-22, RNF-11).
 * CU-08: Editar Producto (RF-22, RNF-11).
 * CU-09: Eliminar Producto - baja lógica (RF-22).
 */
@Service
public class ProductoService {

    public static final String CAMPO_CODIGO = "codigo";
    public static final String CAMPO_NOMBRE = "nombre";
    public static final String CAMPO_DESCRIPCION = "descripcion";
    public static final String CAMPO_TIPO = "tipo";
    public static final String CAMPO_PRESENTACION = "presentacion";
    public static final String CAMPO_PESO = "peso";
    public static final String CAMPO_PRECIO = "precio";
    public static final String CAMPO_EXISTENCIA = "existencia";

    private static final String MSG_SEGURIDAD = "No se puede realizar esta acción por seguridad";
    // CU-07 FA-002
    private static final String MSG_CODIGO_DUPLICADO = "El código ingresado ya pertenece a otro producto registrado";

    // Límites de las columnas NUMERIC de la BD (precio 12,2 · cantidad 12,3 · peso 8,3)
    private static final BigDecimal MAX_PRECIO = new BigDecimal("9999999999.99");
    private static final BigDecimal MAX_CANTIDAD = new BigDecimal("999999999.999");
    private static final BigDecimal MAX_PESO = new BigDecimal("99999.999");

    private final ProductoRepository productoRepository;
    private final ExistenciaRepository existenciaRepository;
    private final BitacoraProductoRepository bitacoraRepository;
    private final UsuarioRepository usuarioRepository;

    public ProductoService(
            ProductoRepository productoRepository,
            ExistenciaRepository existenciaRepository,
            BitacoraProductoRepository bitacoraRepository,
            UsuarioRepository usuarioRepository) {
        this.productoRepository = productoRepository;
        this.existenciaRepository = existenciaRepository;
        this.bitacoraRepository = bitacoraRepository;
        this.usuarioRepository = usuarioRepository;
    }

    /**
     * Error de validación asociado a un campo concreto del formulario
     * (permite a la vista "señalar los campos incorrectos", CU-08 FA-002).
     */
    public static class ProductoInvalidoException extends IllegalArgumentException {

        private final String campo;

        public ProductoInvalidoException(String campo, String mensaje) {
            super(mensaje);
            this.campo = campo;
        }

        public String getCampo() {
            return campo;
        }
    }

    // CU-07: Registrar producto con existencia inicial, estado Activo y bitácora de auditoría
    @Transactional
    public Producto registrarProducto(
            String codigo,
            String nombre,
            String descripcion,
            TipoProducto tipo,
            String presentacion,
            BigDecimal pesoKg,
            BigDecimal precioVenta,
            BigDecimal existenciaInicial,
            String usuarioEnSesion) {

        Usuario admin = obtenerAdministrador(usuarioEnSesion);

        String codigoLimpio = limpiarObligatorio(codigo, CAMPO_CODIGO, "El código es obligatorio.", 30)
                .toUpperCase(Locale.ROOT);
        String nombreLimpio = limpiarObligatorio(nombre, CAMPO_NOMBRE, "El nombre es obligatorio.", 120);
        String descripcionLimpia = limpiarOpcional(descripcion, CAMPO_DESCRIPCION, 255);
        String presentacionLimpia = limpiarObligatorio(
                presentacion, CAMPO_PRESENTACION, "La unidad de medida / presentación es obligatoria.", 60);
        validarTipo(tipo);
        BigDecimal peso = validarPeso(pesoKg);

        // CU-07 paso 3: precio y existencia inicial no pueden ser negativos (RNF-11)
        BigDecimal precio = validarMonto(
                precioVenta, CAMPO_PRECIO, "El precio de venta es obligatorio.",
                "El precio de venta no puede ser negativo.", MAX_PRECIO, 2, false);
        BigDecimal existencia = validarMonto(
                existenciaInicial, CAMPO_EXISTENCIA, "La existencia inicial es obligatoria.",
                "La existencia inicial no puede ser negativa.", MAX_CANTIDAD, 3, false);

        // CU-07 FA-002: código duplicado
        if (productoRepository.existsByCodigoIgnoreCase(codigoLimpio)) {
            throw new ProductoInvalidoException(CAMPO_CODIGO, MSG_CODIGO_DUPLICADO);
        }

        Producto nuevo = new Producto();
        nuevo.setCodigo(codigoLimpio);
        nuevo.setNombre(nombreLimpio);
        nuevo.setDescripcion(descripcionLimpia);
        nuevo.setTipo(tipo);
        nuevo.setPresentacion(presentacionLimpia);
        nuevo.setPesoKg(peso);
        nuevo.setPrecioVenta(precio);
        nuevo.setActivo(true);

        Producto guardado;
        try {
            // flush inmediato para detectar aquí una colisión de código por captura simultánea
            guardado = productoRepository.saveAndFlush(nuevo);
        } catch (DataIntegrityViolationException ex) {
            throw new ProductoInvalidoException(CAMPO_CODIGO, MSG_CODIGO_DUPLICADO);
        }

        Existencia registroExistencia = new Existencia();
        registroExistencia.setProducto(guardado);
        registroExistencia.setCantidad(existencia);
        registroExistencia.setStockMinimo(BigDecimal.ZERO);
        registroExistencia.setActualizado(LocalDateTime.now());
        existenciaRepository.save(registroExistencia);
        guardado.setExistencia(registroExistencia);

        registrarBitacora(guardado, admin, AccionProducto.ALTA,
                "Alta de producto " + guardado.getCodigo()
                        + " | precio: " + precio.toPlainString()
                        + " | existencia inicial: " + existencia.stripTrailingZeros().toPlainString());

        return guardado;
    }

    /**
     * CU-08: Editar producto (nombre, descripción, categoría, unidad de medida, peso y precio).
     * El código y la existencia NO se modifican aquí: el stock solo cambia mediante
     * Registro de Entrada de Almacén (CU-10, RNF-15) y las bajas se hacen en CU-09.
     *
     * @return true si hubo cambios y se guardaron; false si los datos eran idénticos a los vigentes
     */
    @Transactional
    public boolean editarProducto(
            Long id,
            String nombre,
            String descripcion,
            TipoProducto tipo,
            String presentacion,
            BigDecimal pesoKg,
            BigDecimal precioVenta,
            String usuarioEnSesion) {

        Usuario admin = obtenerAdministrador(usuarioEnSesion);

        Producto existente = productoRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("El producto seleccionado no existe."));

        String nombreLimpio = limpiarObligatorio(nombre, CAMPO_NOMBRE, "El nombre es obligatorio.", 120);
        String descripcionLimpia = limpiarOpcional(descripcion, CAMPO_DESCRIPCION, 255);
        String presentacionLimpia = limpiarObligatorio(
                presentacion, CAMPO_PRESENTACION, "La unidad de medida / presentación es obligatoria.", 60);
        validarTipo(tipo);
        BigDecimal peso = validarPeso(pesoKg);

        // CU-08 paso 3 / FA-002: precio válido, estrictamente mayor que cero
        BigDecimal precio = validarMonto(
                precioVenta, CAMPO_PRECIO, "El precio de venta es obligatorio.",
                "El precio de venta debe ser mayor a cero.", MAX_PRECIO, 2, true);

        List<String> cambios = new ArrayList<>();
        registrarCambio(cambios, "nombre", existente.getNombre(), nombreLimpio);
        registrarCambio(cambios, "descripción", existente.getDescripcion(), descripcionLimpia);
        registrarCambio(cambios, "categoría",
                existente.getTipo() != null ? existente.getTipo().getEtiqueta() : null, tipo.getEtiqueta());
        registrarCambio(cambios, "unidad/presentación", existente.getPresentacion(), presentacionLimpia);
        registrarCambioNumerico(cambios, "peso (kg)", existente.getPesoKg(), peso);
        registrarCambioNumerico(cambios, "precio de venta", existente.getPrecioVenta(), precio);

        if (cambios.isEmpty()) {
            return false;
        }

        existente.setNombre(nombreLimpio);
        existente.setDescripcion(descripcionLimpia);
        existente.setTipo(tipo);
        existente.setPresentacion(presentacionLimpia);
        existente.setPesoKg(peso);
        existente.setPrecioVenta(precio);
        productoRepository.save(existente);

        registrarBitacora(existente, admin, AccionProducto.EDICION,
                "Edición de " + existente.getCodigo() + " | " + String.join("; ", cambios));

        return true;
    }

    /**
     * CU-09: Eliminar producto mediante baja lógica. El producto pasa a "Inactivo", deja de estar
     * disponible para nuevas ventas y se conservan su historial de ventas y movimientos contables
     * (no se borra ninguna fila). Se audita el motivo y el usuario ejecutor.
     */
    @Transactional
    public void darDeBajaProducto(Long id, String motivo, String usuarioEnSesion) {
        Usuario admin = obtenerAdministrador(usuarioEnSesion);

        Producto producto = productoRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("El producto seleccionado no existe."));

        // Precondición: producto activo del catálogo
        if (!Boolean.TRUE.equals(producto.getActivo())) {
            throw new IllegalArgumentException("El producto " + producto.getCodigo() + " ya se encuentra inactivo.");
        }

        String motivoLimpio = limpiarOpcional(motivo, "motivo", 500);

        producto.setActivo(false);
        productoRepository.save(producto);

        registrarBitacora(producto, admin, AccionProducto.BAJA,
                "Baja lógica de " + producto.getCodigo()
                        + " | motivo: " + (motivoLimpio != null ? motivoLimpio : "No especificado")
                        + " | existencia al momento de la baja: "
                        + producto.getStockActual().stripTrailingZeros().toPlainString());
    }

    // ---------------------------------------------------------------------
    // Utilidades privadas
    // ---------------------------------------------------------------------

    // Precondición de CU-07 / CU-08: sesión iniciada con rol Administrador activo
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

    private void registrarBitacora(Producto producto, Usuario usuario, AccionProducto accion, String detalle) {
        BitacoraProducto registro = new BitacoraProducto();
        registro.setProducto(producto);
        registro.setUsuario(usuario);
        registro.setAccion(accion);
        registro.setDetalle(detalle.length() > 1000 ? detalle.substring(0, 997) + "..." : detalle);
        registro.setFecha(LocalDateTime.now());
        bitacoraRepository.save(registro);
    }

    private String limpiarObligatorio(String valor, String campo, String mensajeVacio, int longitudMaxima) {
        if (valor == null || valor.isBlank()) {
            throw new ProductoInvalidoException(campo, mensajeVacio);
        }
        String limpio = valor.trim();
        if (limpio.length() > longitudMaxima) {
            throw new ProductoInvalidoException(campo,
                    "No puede exceder " + longitudMaxima + " caracteres.");
        }
        return limpio;
    }

    private String limpiarOpcional(String valor, String campo, int longitudMaxima) {
        if (valor == null || valor.isBlank()) {
            return null;
        }
        String limpio = valor.trim();
        if (limpio.length() > longitudMaxima) {
            throw new ProductoInvalidoException(campo,
                    "No puede exceder " + longitudMaxima + " caracteres.");
        }
        return limpio;
    }

    private void validarTipo(TipoProducto tipo) {
        if (tipo == null) {
            throw new ProductoInvalidoException(CAMPO_TIPO, "Debe seleccionar una categoría.");
        }
    }

    private BigDecimal validarPeso(BigDecimal pesoKg) {
        if (pesoKg == null) {
            return null; // el peso es opcional (ej. medicamentos)
        }
        if (pesoKg.signum() <= 0) {
            throw new ProductoInvalidoException(CAMPO_PESO, "El peso debe ser mayor a cero.");
        }
        BigDecimal redondeado = pesoKg.setScale(3, RoundingMode.HALF_UP);
        if (redondeado.compareTo(MAX_PESO) > 0) {
            throw new ProductoInvalidoException(CAMPO_PESO, "El peso excede el valor máximo permitido.");
        }
        return redondeado;
    }

    private BigDecimal validarMonto(
            BigDecimal valor,
            String campo,
            String mensajeVacio,
            String mensajeInvalido,
            BigDecimal maximo,
            int escala,
            boolean debeSerMayorACero) {

        if (valor == null) {
            throw new ProductoInvalidoException(campo, mensajeVacio);
        }
        boolean invalido = debeSerMayorACero ? valor.signum() <= 0 : valor.signum() < 0;
        if (invalido) {
            throw new ProductoInvalidoException(campo, mensajeInvalido);
        }
        BigDecimal redondeado = valor.setScale(escala, RoundingMode.HALF_UP);
        if (redondeado.compareTo(maximo) > 0) {
            throw new ProductoInvalidoException(campo, "El valor excede el máximo permitido.");
        }
        return redondeado;
    }

    private void registrarCambio(List<String> cambios, String etiqueta, String anterior, String nuevo) {
        if (!Objects.equals(anterior, nuevo)) {
            cambios.add(etiqueta + ": '" + (anterior == null ? "" : anterior) + "' → '"
                    + (nuevo == null ? "" : nuevo) + "'");
        }
    }

    private void registrarCambioNumerico(List<String> cambios, String etiqueta, BigDecimal anterior, BigDecimal nuevo) {
        boolean iguales = (anterior == null && nuevo == null)
                || (anterior != null && nuevo != null && anterior.compareTo(nuevo) == 0);
        if (!iguales) {
            cambios.add(etiqueta + ": " + (anterior == null ? "-" : anterior.toPlainString())
                    + " → " + (nuevo == null ? "-" : nuevo.toPlainString()));
        }
    }
}
