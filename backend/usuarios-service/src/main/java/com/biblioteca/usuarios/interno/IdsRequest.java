package com.biblioteca.usuarios.interno;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/** Cuerpo de las consultas internas por lote de estado y resumen. */
public record IdsRequest(@NotNull @Size(max = UsuariosInternosController.MAX_IDS) List<@NotNull Long> ids) {}
