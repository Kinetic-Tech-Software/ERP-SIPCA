package com.kinetictech.sipca.repository;

import com.kinetictech.sipca.model.Rol;
import com.kinetictech.sipca.model.Usuario;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface UsuarioRepository extends JpaRepository<Usuario, Long>, JpaSpecificationExecutor<Usuario> {

    Optional<Usuario> findByNombreUsuario(String nombreUsuario);

    boolean existsByNombreUsuarioIgnoreCase(String nombreUsuario);

    boolean existsByNombreUsuarioIgnoreCaseAndIdNot(String nombreUsuario, Long id);

    long countByRolAndActivoTrue(Rol rol);

    // CU-19: lista de cajeros para el filtro del historial
    List<Usuario> findByRolOrderByNombreCompletoAsc(Rol rol);
}
