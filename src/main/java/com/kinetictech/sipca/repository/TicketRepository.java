package com.kinetictech.sipca.repository;

import com.kinetictech.sipca.model.Ticket;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface TicketRepository extends JpaRepository<Ticket, Long>, JpaSpecificationExecutor<Ticket> {

    // CU-16: número de ventas (tickets) emitidas en el turno
    long countByTurno_Id(Long idTurno);
}
