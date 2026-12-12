package com.kinetictech.sipca.repository;

import com.kinetictech.sipca.model.IncidenciaProduccion;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface IncidenciaProduccionRepository extends JpaRepository<IncidenciaProduccion, Long> {

    long countByAtendidaFalse();

    List<IncidenciaProduccion> findByAtendidaFalseOrderByFechaDesc();
}
