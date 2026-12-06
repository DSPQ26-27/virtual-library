package com.biblioteca.catalogo.interno;

import com.biblioteca.catalogo.EstadoEjemplar;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

/** Un aviso del outbox de Préstamos: estado de circulación de un ejemplar y su versión. */
public record EstadoEjemplarAviso(@NotNull @Positive Long ejemplarId, @NotNull EstadoEjemplar estado,
                                  @NotNull @PositiveOrZero Long version) {}
