package com.kinetictech.sipca.repository;

import com.kinetictech.sipca.model.Pedido;
import jakarta.persistence.LockModeType;
import com.kinetictech.sipca.model.EstadoPedido;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PedidoRepository extends JpaRepository<Pedido, Long> {

    // CU-12: bloquea el pedido para que Caja y Vitrina no lo cambien al mismo tiempo
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Pedido p where p.id = :id")
    Optional<Pedido> buscarParaActualizar(@Param("id") Long id);

    @Query("""
            select p from Pedido p
            where p.fechaCreacion >= :desde and p.fechaCreacion < :hasta
            order by p.fechaCreacion desc
            """)
    List<Pedido> buscarPorRango(
            @Param("desde") LocalDateTime desde,
            @Param("hasta") LocalDateTime hasta);

    // CU-14: bandeja de pedidos pendientes por cobrar (los más antiguos primero)
    List<Pedido> findByEstadoOrderByFechaCreacionAsc(EstadoPedido estado);

    // CU-14: bandeja de Caja. Pedidos pendientes de cobro y los que este mismo cajero dejó abiertos
    // (EN_COBRO), para poder retomarlos. Los más antiguos primero.
    @Query("""
            select p from Pedido p
            where p.estado = com.kinetictech.sipca.model.EstadoPedido.PENDIENTE_COBRO
               or (p.estado = com.kinetictech.sipca.model.EstadoPedido.EN_COBRO
                   and p.usuarioCobro.id = :idCajero)
            order by p.fechaCreacion asc
            """)
    List<Pedido> buscarBandejaDeCobro(@Param("idCajero") Long idCajero);

    // CU-16: pedidos que el cajero dejó abiertos para cobro; se liberan al cerrar el turno
    List<Pedido> findByEstadoAndUsuarioCobro_Id(EstadoPedido estado, Long idUsuario);
}
