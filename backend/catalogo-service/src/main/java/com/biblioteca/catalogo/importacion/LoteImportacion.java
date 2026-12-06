package com.biblioteca.catalogo.importacion;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/** Cuerpo de POST /internal/importacion/lotes: hasta 5.000 libros por llamada. */
public record LoteImportacion(@NotNull @Size(max = 5000) List<@Valid @NotNull LibroImportado> libros) {}
