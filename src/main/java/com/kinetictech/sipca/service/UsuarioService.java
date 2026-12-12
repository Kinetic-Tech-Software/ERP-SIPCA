package com.kinetictech.sipca.service;

import com.kinetictech.sipca.model.Rol;
import com.kinetictech.sipca.model.Usuario;
import com.kinetictech.sipca.repository.UsuarioRepository;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UsuarioService {

    private static final String MSG_SEGURIDAD = "No se puede realizar esta acción por seguridad";

    private final UsuarioRepository usuarioRepository;
    private final BCryptPasswordEncoder passwordEncoder;

    public UsuarioService(UsuarioRepository usuarioRepository) {
        this.usuarioRepository = usuarioRepository;
        this.passwordEncoder = new BCryptPasswordEncoder();
    }

    // CU-02: Consultar usuarios (activos e inactivos) con filtros
    @Transactional(readOnly = true)
    public List<Usuario> listarUsuarios(String busqueda, Rol rol, Boolean activo) {
        Specification<Usuario> spec = (root, query, cb) -> {
            List<Predicate> filtros = new ArrayList<>();

            if (busqueda != null && !busqueda.isBlank()) {
                String patron = "%" + busqueda.trim().toLowerCase() + "%";
                Predicate porNombre = cb.like(cb.lower(root.get("nombreCompleto")), patron);
                Predicate porUsuario = cb.like(cb.lower(root.get("nombreUsuario")), patron);
                filtros.add(cb.or(porNombre, porUsuario));
            }

            if (rol != null) {
                filtros.add(cb.equal(root.get("rol"), rol));
            }

            if (activo != null) {
                filtros.add(cb.equal(root.get("activo"), activo));
            }

            return cb.and(filtros.toArray(new Predicate[0]));
        };

        return usuarioRepository.findAll(spec, Sort.by(Sort.Direction.ASC, "id"));
    }

    // CU-03: Crear usuario con validación de unicidad y BCrypt
    @Transactional
    public Usuario crearUsuario(String nombreCompleto, String nombreUsuario, String contrasenaPlana, Rol rol) {
        String nombreLimpio = limpiarObligatorio(nombreCompleto, "El nombre completo es obligatorio.");
        String usuarioLimpio = limpiarObligatorio(nombreUsuario, "El nombre de usuario es obligatorio.");

        if (rol == null) {
            throw new IllegalArgumentException("Debe seleccionar un rol.");
        }
        if (usuarioRepository.existsByNombreUsuarioIgnoreCase(usuarioLimpio)) {
            throw new IllegalArgumentException("El nombre de usuario ya está registrado. Elija otro.");
        }

        validarFormatoContrasena(contrasenaPlana);

        Usuario nuevo = new Usuario();
        nuevo.setNombreCompleto(nombreLimpio);
        nuevo.setNombreUsuario(usuarioLimpio);
        nuevo.setContrasenaHash(passwordEncoder.encode(contrasenaPlana));
        nuevo.setRol(rol);
        nuevo.setActivo(true);
        nuevo.setIntentosFallidos(0);

        return usuarioRepository.save(nuevo);
    }

    // CU-04: Editar usuario (conserva contraseña si viene vacía y protege al último ADMIN)
    @Transactional
    public Usuario editarUsuario(
            Long id,
            String nombreCompleto,
            String nombreUsuario,
            String nuevaContrasena,
            Rol nuevoRol,
            boolean nuevoActivo,
            String usuarioEnSesion) {

        Usuario existente = usuarioRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("El usuario seleccionado no existe."));

        String nombreLimpio = limpiarObligatorio(nombreCompleto, "El nombre completo es obligatorio.");
        String usuarioLimpio = limpiarObligatorio(nombreUsuario, "El nombre de usuario es obligatorio.");

        if (nuevoRol == null) {
            throw new IllegalArgumentException("Debe seleccionar un rol.");
        }
        if (usuarioRepository.existsByNombreUsuarioIgnoreCaseAndIdNot(usuarioLimpio, id)) {
            throw new IllegalArgumentException("El nombre de usuario ya pertenece a otra cuenta.");
        }

        boolean esMismoUsuario = usuarioEnSesion != null
                && existente.getNombreUsuario().equalsIgnoreCase(usuarioEnSesion);

        // RF-35: Un administrador no puede desactivarse ni quitarse su propio rol ADMIN
        if (esMismoUsuario && (!nuevoActivo || (existente.getRol() == Rol.ADMIN && nuevoRol != Rol.ADMIN))) {
            throw new IllegalArgumentException(MSG_SEGURIDAD);
        }

        // RF-35: No dejar al sistema sin al menos un ADMIN activo
        boolean eraAdminActivo = existente.getRol() == Rol.ADMIN && Boolean.TRUE.equals(existente.getActivo());
        boolean dejaraDeSerAdminActivo = !nuevoActivo || nuevoRol != Rol.ADMIN;

        if (eraAdminActivo && dejaraDeSerAdminActivo && usuarioRepository.countByRolAndActivoTrue(Rol.ADMIN) <= 1) {
            throw new IllegalArgumentException(MSG_SEGURIDAD);
        }

        existente.setNombreCompleto(nombreLimpio);
        existente.setNombreUsuario(usuarioLimpio);
        existente.setRol(nuevoRol);
        existente.setActivo(nuevoActivo);

        // Si se ingresó nueva contraseña, validar y cifrar; si se dejó vacía, mantener la actual
        if (nuevaContrasena != null && !nuevaContrasena.isBlank()) {
            validarFormatoContrasena(nuevaContrasena);
            existente.setContrasenaHash(passwordEncoder.encode(nuevaContrasena));
        }

        return usuarioRepository.save(existente);
    }

    // CU-05: Baja lógica de usuario (cambia activo a false, no elimina historial)
    @Transactional
    public void desactivarUsuario(Long id, String usuarioEnSesion) {
        Usuario existente = usuarioRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("El usuario seleccionado no existe."));

        boolean esMismoUsuario = usuarioEnSesion != null
                && existente.getNombreUsuario().equalsIgnoreCase(usuarioEnSesion);

        if (esMismoUsuario) {
            throw new IllegalArgumentException(MSG_SEGURIDAD);
        }

        boolean esAdminActivo = existente.getRol() == Rol.ADMIN && Boolean.TRUE.equals(existente.getActivo());
        if (esAdminActivo && usuarioRepository.countByRolAndActivoTrue(Rol.ADMIN) <= 1) {
            throw new IllegalArgumentException(MSG_SEGURIDAD);
        }

        existente.setActivo(false);
        usuarioRepository.save(existente);
    }

    private String limpiarObligatorio(String valor, String mensajeError) {
        if (valor == null || valor.isBlank()) {
            throw new IllegalArgumentException(mensajeError);
        }
        return valor.trim();
    }

    // RF-34 / CU-03 FA-001: Formato de seguridad mínimo (8+ caracteres, mayúscula, minúscula y número)
    private void validarFormatoContrasena(String contrasena) {
        if (contrasena == null || contrasena.length() < 8) {
            throw new IllegalArgumentException("La contraseña debe tener al menos 8 caracteres.");
        }
        boolean tieneMayuscula = contrasena.chars().anyMatch(Character::isUpperCase);
        boolean tieneMinuscula = contrasena.chars().anyMatch(Character::isLowerCase);
        boolean tieneNumero = contrasena.chars().anyMatch(Character::isDigit);

        if (!tieneMayuscula || !tieneMinuscula || !tieneNumero) {
            throw new IllegalArgumentException(
                    "Contraseña débil: debe incluir al menos una mayúscula, una minúscula y un número.");
        }
    }
}