package com.biblioteca.prestamos.prestamo;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Circulación de un ejemplar (§4 de ARQUITECTURA-MICROSERVICIOS): la fuente de verdad de si una copia
 * se puede prestar. La ficha es de Catálogo; aquí solo hay lo que deciden los préstamos y una copia del
 * código para mostrarlo en los préstamos sin preguntar a Catálogo.
 *
 * <p>{@code estado} es PRESTADO cuando hay un préstamo activo o cuando el bibliotecario la marca como no
 * disponible a mano; {@code version} crece en cada cambio de estado y ordena los avisos del outbox.
 */
@Entity
@Table(name = "ejemplares_circulacion")
public class EjemplarCirculacion {

    public static final String DISPONIBLE = "DISPONIBLE";
    public static final String PRESTADO = "PRESTADO";

    @Id @Column(name = "ejemplar_id")
    private Long ejemplarId;
    @Column(name = "libro_id", nullable = false)
    private Long libroId;
    @Column(nullable = false)
    private boolean activo;
    @Column(name = "libro_retirado", nullable = false)
    private boolean libroRetirado;
    @Column(nullable = false, length = 20)
    private String estado;
    @Column(nullable = false)
    private long version;
    @Column(length = 50)
    private String codigo;

    protected EjemplarCirculacion() {}

    public EjemplarCirculacion(long ejemplarId, long libroId) {
        this.ejemplarId = ejemplarId;
        this.libroId = libroId;
        this.activo = true;
        this.estado = DISPONIBLE;
    }

    public Long getEjemplarId() { return ejemplarId; }
    public Long getLibroId() { return libroId; }
    public boolean isActivo() { return activo; }
    public boolean isLibroRetirado() { return libroRetirado; }
    public String getEstado() { return estado; }
    public long getVersion() { return version; }
    public String getCodigo() { return codigo; }

    /** Se puede prestar o asignar: activa, de un libro no retirado y DISPONIBLE. */
    public boolean isPrestable() {
        return activo && !libroRetirado && DISPONIBLE.equals(estado);
    }

    /** Marca la copia como PRESTADO (sube la versión). */
    public void prestar() { cambiarEstado(PRESTADO); }

    /** Marca la copia como DISPONIBLE (sube la versión). */
    public void liberar() { cambiarEstado(DISPONIBLE); }

    /** Cambia el estado y la versión solo si cambia algo (las repeticiones no generan avisos). */
    public boolean cambiarEstado(String nuevo) {
        if (!DISPONIBLE.equals(nuevo) && !PRESTADO.equals(nuevo)) {
            throw new IllegalArgumentException("Estado de circulación no válido: " + nuevo);
        }
        if (nuevo.equals(estado)) return false;
        estado = nuevo;
        version++;
        return true;
    }

    /** Alta o baja de la copia en circulación (lo pide Catálogo). */
    public void setActivo(boolean activo) { this.activo = activo; }

    /** El libro se ha retirado del catálogo: la copia deja de poder prestarse. */
    public void retirarLibro() { this.libroRetirado = true; }

    /** Copia del código de la ficha de Catálogo; null deja el que hubiera. */
    public void setCodigo(String codigo) { if (codigo != null) this.codigo = codigo; }
}
