package com.kinetictech.sipca.repository;

import com.kinetictech.sipca.model.EstadoOrden;
import com.kinetictech.sipca.model.OrdenPreparacion;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OrdenPreparacionRepository extends JpaRepository<OrdenPreparacion, Long> {

    // CU-17: cola de producción, en orden cronológico por hora de pago
    @Query("""
            select o from OrdenPreparacion o
            where o.estado in :estados
            order by o.pedido.fechaPago asc, o.id asc
            """)
    List<OrdenPreparacion> buscarCola(@Param("estados") Collection<EstadoOrden> estados);

    // CU-18: bloquea la orden para que dos operadores no la cierren al mismo tiempo
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from OrdenPreparacion o where o.id = :id")
    Optional<OrdenPreparacion> buscarParaActualizar(@Param("id") Long id);

    // CU-19: estado de surtido de una venta
    List<OrdenPreparacion> findByPedido_IdIn(Collection<Long> idsPedido);
}
