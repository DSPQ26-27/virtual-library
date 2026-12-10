package com.biblioteca.catalogo;

import java.util.List;
import java.util.Collection;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Acceso a la tabla {@code libros}: búsquedas con filtros, categorías e ISBN. */
public interface LibroRepository extends JpaRepository<Libro, Long>, JpaSpecificationExecutor<Libro> {

    /** Una categoría por grupo, conservando una grafía existente y sin cargar entidades. */
    @Query("""
        SELECT MIN(TRIM(l.categoria)) FROM Libro l
        WHERE l.categoria IS NOT NULL AND TRIM(l.categoria) <> ''
          AND l.retirado = false
        GROUP BY LOWER(TRIM(l.categoria))
        ORDER BY LOWER(TRIM(l.categoria))
        """)
    List<String> findCategorias();

    /** Ids de los libros cuyo ISBN, sin guiones ni espacios, coincide con el indicado (#51). */
    @Query("""
        SELECT l.id FROM Libro l
        WHERE UPPER(REPLACE(REPLACE(l.isbn, '-', ''), ' ', '')) = :isbn
        """)
    List<Long> findIdsByIsbnNormalizado(@Param("isbn") String isbn);

    /** Resumen de varios libros (API interna para Préstamos), sin cargar entidades. */
    @Query("""
        SELECT new com.biblioteca.catalogo.interno.LibroResumen(l.id, l.titulo, l.autor, l.isbn, l.retirado)
        FROM Libro l WHERE l.id IN :ids ORDER BY l.id
        """)
    List<com.biblioteca.catalogo.interno.LibroResumen> findResumenes(@Param("ids") Collection<Long> ids);
}
