package com.biblioteca.catalogo.interno;

import com.biblioteca.catalogo.EjemplarRepository;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Aplica los avisos del outbox de Préstamos a la réplica {@code ejemplares.estado} (§4.6). Cada aviso
 * solo cuenta si su versión es más nueva que la guardada: un lote repetido, un reintento o avisos
 * desordenados dejan el mismo resultado. Los ejemplares desconocidos se ignoran.
 */
@Service
public class ReplicaEstadoService {

    private final EjemplarRepository ejemplares;

    public ReplicaEstadoService(EjemplarRepository ejemplares) {
        this.ejemplares = ejemplares;
    }

    /** Devuelve cuántos avisos han cambiado la réplica. */
    @Transactional
    public int aplicar(List<EstadoEjemplarAviso> avisos) {
        int aplicados = 0;
        // Orden por versión: dentro de un mismo lote, el aviso más nuevo de cada ejemplar gana
        for (EstadoEjemplarAviso aviso : avisos.stream()
                .sorted(Comparator.comparing(EstadoEjemplarAviso::version)).toList()) {
            aplicados += ejemplares.aplicarEstadoSiEsMasNuevo(aviso.ejemplarId(), aviso.estado(), aviso.version());
        }
        return aplicados;
    }
}
