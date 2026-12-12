package com.kinetictech.sipca.repository;

import com.kinetictech.sipca.model.EstadoTurno;
import com.kinetictech.sipca.model.TurnoCaja;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TurnoCajaRepository extends JpaRepository<TurnoCaja, Long>, JpaSpecificationExecutor<TurnoCaja> {

    Optional<TurnoCaja> findFirstByUsuario_IdAndEstado(Long idUsuario, EstadoTurno estado);

    // CU-15 / CU-16: bloquea el turno para que un cobro y el cierre no se crucen
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from TurnoCaja t where t.usuario.id = :idUsuario and t.estado = :estado")
    Optional<TurnoCaja> buscarParaActualizar(@Param("idUsuario") Long idUsuario, @Param("estado") EstadoTurno estado);
}
