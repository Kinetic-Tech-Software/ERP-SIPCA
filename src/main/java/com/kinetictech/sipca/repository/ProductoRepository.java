package com.kinetictech.sipca.repository;

import com.kinetictech.sipca.model.Producto;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface ProductoRepository extends JpaRepository<Producto, Long>, JpaSpecificationExecutor<Producto> {

    boolean existsByCodigoIgnoreCase(String codigo);

    // CU-10: solo productos activos del catálogo pueden recibir mercancía
    List<Producto> findByActivoTrueOrderByNombreAsc();
}
