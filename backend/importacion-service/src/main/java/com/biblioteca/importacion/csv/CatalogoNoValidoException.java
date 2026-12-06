package com.biblioteca.importacion.csv;

import java.util.List;

/** El ZIP o sus CSV no superan la validación: no se envía nada a Catálogo. */
public class CatalogoNoValidoException extends RuntimeException {

    private final List<String> errores;

    public CatalogoNoValidoException(List<String> errores) {
        super("El catálogo a importar no es válido: " + errores.size() + " errores.");
        this.errores = List.copyOf(errores);
    }

    public List<String> getErrores() {
        return errores;
    }
}
