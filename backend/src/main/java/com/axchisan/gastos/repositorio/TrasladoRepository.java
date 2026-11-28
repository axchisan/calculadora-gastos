package com.axchisan.gastos.repositorio;

import com.axchisan.gastos.dominio.Traslado;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TrasladoRepository extends JpaRepository<Traslado, UUID> {

    @Query("""
            SELECT t FROM Traslado t JOIN FETCH t.origen JOIN FETCH t.destino
             WHERE t.usuario.id = :usuarioId AND t.fecha BETWEEN :desde AND :hasta
             ORDER BY t.fecha DESC, t.createdAt DESC
            """)
    List<Traslado> entre(@Param("usuarioId") UUID usuarioId, @Param("desde") LocalDate desde,
                         @Param("hasta") LocalDate hasta);

    @Query("SELECT t FROM Traslado t JOIN FETCH t.origen JOIN FETCH t.destino WHERE t.id = :id")
    Optional<Traslado> buscarConCuentas(@Param("id") UUID id);

    @Query("SELECT t FROM Traslado t WHERE t.usuario.id = :usuarioId AND t.id = :id")
    Optional<Traslado> buscarDelUsuario(@Param("usuarioId") UUID usuarioId, @Param("id") UUID id);
}
