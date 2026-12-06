package com.biblioteca.catalogo.interno;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/** Lote de ids: {"ids": [1, 2, 3]} (máximo 1000 por llamada). */
public record IdsRequest(@NotNull @Size(max = 1000) List<@NotNull Long> ids) {}
