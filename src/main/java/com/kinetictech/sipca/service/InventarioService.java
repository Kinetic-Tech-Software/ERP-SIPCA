package com.kinetictech.sipca.service;

import com.kinetictech.sipca.model.Producto;
import com.kinetictech.sipca.model.TipoProducto;
import com.kinetictech.sipca.repository.ProductoRepository;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class InventarioService {

    private final ProductoRepository productoRepository;

    public InventarioService(ProductoRepository productoRepository) {
        this.productoRepository = productoRepository;
    }

    // CU-06: Consulta paginada con filtros por código/nombre, categoría y estado
    @Transactional(readOnly = true)
    public Page<Producto> consultarInventario(
            String busqueda,
            TipoProducto tipo,
            Boolean activo,
            int pagina,
            int tamanoPagina) {

        Specification<Producto> spec = (root, query, cb) -> {
            List<Predicate> filtros = new ArrayList<>();

            if (busqueda != null && !busqueda.isBlank()) {
                String patron = "%" + busqueda.trim().toLowerCase() + "%";
                Predicate porCodigo = cb.like(cb.lower(root.get("codigo")), patron);
                Predicate porNombre = cb.like(cb.lower(root.get("nombre")), patron);
                filtros.add(cb.or(porCodigo, porNombre));
            }

            if (tipo != null) {
                filtros.add(cb.equal(root.get("tipo"), tipo));
            }

            if (activo != null) {
                filtros.add(cb.equal(root.get("activo"), activo));
            }

            return cb.and(filtros.toArray(new Predicate[0]));
        };

        int paginaSegura = Math.max(pagina, 0);
        int tamanoSeguro = Math.max(tamanoPagina, 1);
        Pageable pageable = PageRequest.of(paginaSegura, tamanoSeguro, Sort.by(Sort.Direction.ASC, "id"));

        return productoRepository.findAll(spec, pageable);
    }
}