package com.kinetictech.sipca.repository;

import com.kinetictech.sipca.model.Existencia;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ExistenciaRepository extends JpaRepository<Existencia, Long> {

    // CU-10: bloquea la fila para que dos entradas simultáneas no pisen el stock
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Existencia e where e.idProducto = :idProducto")
    Optional<Existencia> buscarParaActualizar(@Param("idProducto") Long idProducto);
}
