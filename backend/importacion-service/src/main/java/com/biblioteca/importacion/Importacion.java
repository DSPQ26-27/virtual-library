package com.biblioteca.importacion;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.util.List;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Una importación del catálogo: estado, filas leídas y enviadas, libros nuevos y errores. */
@Entity
@Table(name = "importaciones")
public class Importacion {

    /** Errores guardados como máximo (el resto se resume con el total). */
    static final int MAX_ERRORES = 50;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private EstadoImportacion estado = EstadoImportacion.PENDIENTE;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private ModoImportacion modo;

    @Column(nullable = false, length = 500)
    private String archivo;

    @Column(name = "solicitada_por")
    private Long solicitadaPor;

    @Column(name = "filas_totales", nullable = false)
    private int filasTotales;

    @Column(name = "filas_procesadas", nullable = false)
    private int filasProcesadas;

    @Column(name = "libros_insertados", nullable = false)
    private int librosInsertados;

    @Column(name = "libros_existentes", nullable = false)
    private int librosExistentes;

    @Column(name = "ejemplares_sincronizados", nullable = false)
    private int ejemplaresSincronizados;

    @Column(columnDefinition = "TEXT")
    private String errores;

    @Column(name = "creada_en", nullable = false)
    private LocalDateTime creadaEn = LocalDateTime.now();

    @Column(name = "iniciada_en")
    private LocalDateTime iniciadaEn;

    @Column(name = "finalizada_en")
    private LocalDateTime finalizadaEn;

    protected Importacion() {}

    public Importacion(ModoImportacion modo, String archivo, Long solicitadaPor) {
        this.modo = modo;
        this.archivo = archivo;
        this.solicitadaPor = solicitadaPor;
    }

    public void iniciar() {
        estado = EstadoImportacion.EN_CURSO;
        iniciadaEn = LocalDateTime.now();
    }

    public void leidas(int filas) { filasTotales = filas; }

    public void loteEnviado(int filas, int insertados, int existentes) {
        filasProcesadas += filas;
        librosInsertados += insertados;
        librosExistentes += existentes;
    }

    public void completar(int ejemplares) {
        ejemplaresSincronizados = ejemplares;
        estado = EstadoImportacion.COMPLETADA;
        finalizadaEn = LocalDateTime.now();
    }

    public void fallar(List<String> motivos) {
        List<String> guardados = motivos.size() > MAX_ERRORES ? motivos.subList(0, MAX_ERRORES) : motivos;
        StringBuilder texto = new StringBuilder(String.join("\n", guardados));
        if (motivos.size() > MAX_ERRORES) {
            texto.append("\n… y ").append(motivos.size() - MAX_ERRORES).append(" errores más.");
        }
        errores = texto.toString();
        estado = EstadoImportacion.FALLIDA;
        finalizadaEn = LocalDateTime.now();
    }

    public boolean terminada() {
        return estado == EstadoImportacion.COMPLETADA || estado == EstadoImportacion.FALLIDA;
    }

    public Long getId() { return id; }
    public EstadoImportacion getEstado() { return estado; }
    public ModoImportacion getModo() { return modo; }
    public String getArchivo() { return archivo; }
    public Long getSolicitadaPor() { return solicitadaPor; }
    public int getFilasTotales() { return filasTotales; }
    public int getFilasProcesadas() { return filasProcesadas; }
    public int getLibrosInsertados() { return librosInsertados; }
    public int getLibrosExistentes() { return librosExistentes; }
    public int getEjemplaresSincronizados() { return ejemplaresSincronizados; }
    public String getErrores() { return errores; }
    public LocalDateTime getCreadaEn() { return creadaEn; }
    public LocalDateTime getIniciadaEn() { return iniciadaEn; }
    public LocalDateTime getFinalizadaEn() { return finalizadaEn; }
}
