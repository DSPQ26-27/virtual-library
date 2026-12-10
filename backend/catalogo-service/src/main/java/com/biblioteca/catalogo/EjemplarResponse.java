package com.biblioteca.catalogo;

/** Una copia tal como la ve el personal: código, estado y si está activa. */
public record EjemplarResponse(Long id, String codigo, EstadoEjemplar estado, boolean activo) {

    static EjemplarResponse from(Ejemplar ejemplar) {
        return new EjemplarResponse(ejemplar.getId(), ejemplar.getCodigo(),
            ejemplar.getEstado(), ejemplar.isActivo());
    }
}
