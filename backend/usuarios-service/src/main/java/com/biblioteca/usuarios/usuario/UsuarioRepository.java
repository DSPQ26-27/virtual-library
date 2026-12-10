package com.biblioteca.usuarios.usuario;

import java.util.Optional;
import java.util.List;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Acceso a la tabla de usuarios: búsqueda por correo, búsquedas paginadas y bloqueos para administración. */
public interface UsuarioRepository extends JpaRepository<Usuario, Long> {

    Optional<Usuario> findByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCase(String email);

    @Query("SELECT u FROM Usuario u WHERE LOCATE(:q, LOWER(u.nombre)) > 0 OR LOCATE(:q, LOWER(u.email)) > 0")
    Page<Usuario> buscarAdministracion(@Param("q") String q, Pageable pagina);

    /** Actor y destinatario en orden estable: evita cambios perdidos y bloqueos cruzados entre administradores. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM Usuario u WHERE u.id IN :ids ORDER BY u.id")
    List<Usuario> bloquearPorIds(@Param("ids") List<Long> ids);
}
