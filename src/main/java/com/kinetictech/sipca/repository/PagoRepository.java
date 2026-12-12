package com.kinetictech.sipca.repository;

import com.kinetictech.sipca.model.Pago;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PagoRepository extends JpaRepository<Pago, Long> {

    // CU-16: importe cobrado en el turno agrupado por método de pago ([MetodoPago, BigDecimal])
    @Query("select p.metodo, sum(p.monto) from Pago p where p.turno.id = :idTurno group by p.metodo")
    List<Object[]> totalesPorMetodo(@Param("idTurno") Long idTurno);

    // CU-19: métodos de pago de un conjunto de ventas
    List<Pago> findByPedido_IdIn(Collection<Long> idsPedido);
}
