package com.biblioteca.catalogo;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Ficha de una copia de un libro. {@code estado} es una réplica de lectura del estado de circulación
 * (Préstamos lo decide y lo envía por el outbox); {@code versionCirculacion} ordena esos avisos.
 */
@Entity
@Table(name = "ejemplares")
public class Ejemplar {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "libro_id", nullable = false)
    private Libro libro;

    @Column(nullable = false, unique = true, length = 50)
    private String codigo;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR) // la columna es VARCHAR, no un tipo ENUM de la base de datos
    @Column(nullable = false, length = 20)
    private EstadoEjemplar estado = EstadoEjemplar.DISPONIBLE;

    @Column(nullable = false)
    private boolean activo = true;

    @Column(name = "version_circulacion", nullable = false)
    private long versionCirculacion;

    protected Ejemplar() {}

    public Ejemplar(Libro libro, String codigo) {
        this.libro = libro;
        this.codigo = codigo;
    }

    public Long getId() { return id; }
    public Libro getLibro() { return libro; }
    public String getCodigo() { return codigo; }
    public EstadoEjemplar getEstado() { return estado; }
    public boolean isActivo() { return activo; }
    public long getVersionCirculacion() { return versionCirculacion; }

    /** Cambia el código de la copia y su estado manual (lo edita el bibliotecario). */
    public void actualizarDatos(String codigo, EstadoEjemplar estado) {
        this.codigo = codigo;
        this.estado = estado;
    }

    /** Retirada lógica: conserva el ejemplar y su historial de préstamos. */
    public void retirar() {
        this.activo = false;
    }

    /** Disponible según la réplica: activo (no dado de baja) y no prestado. */
    public boolean isPrestable() {
        return activo && estado == EstadoEjemplar.DISPONIBLE;
    }

    /**
     * Aplica el estado que confirma circulación (respuesta del PUT o aviso del outbox) solo si su
     * versión no es más antigua que la guardada: los avisos repetidos o desordenados no hacen daño.
     */
    public boolean aplicarCirculacion(String estadoCirculacion, long version) {
        if (version < versionCirculacion) return false;
        this.estado = EstadoEjemplar.valueOf(estadoCirculacion);
        this.versionCirculacion = version;
        return true;
    }
}
