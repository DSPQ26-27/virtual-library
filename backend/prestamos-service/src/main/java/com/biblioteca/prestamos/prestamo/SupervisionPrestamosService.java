package com.biblioteca.prestamos.prestamo;

import com.biblioteca.prestamos.catalogo.CatalogoRemoto;
import com.biblioteca.prestamos.usuarios.UsuariosRemotos;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Consulta de solo lectura para personal: página local y enriquecimiento por lotes fuera de la transacción. */
@Service
public class SupervisionPrestamosService {
    private static final Set<String> FECHAS_ORDENABLES = Set.of("fechaPrestamo", "fechaDevolucion");

    private final PrestamoRepository prestamos;
    private final UsuariosRemotos usuarios;
    private final CatalogoRemoto catalogo;
    private final TransactionTemplate lectura;

    public SupervisionPrestamosService(PrestamoRepository prestamos, UsuariosRemotos usuarios,
            CatalogoRemoto catalogo, PlatformTransactionManager transacciones) {
        this.prestamos = prestamos;
        this.usuarios = usuarios;
        this.catalogo = catalogo;
        this.lectura = new TransactionTemplate(transacciones);
        this.lectura.setReadOnly(true);
    }

    /** Lee la página localmente y luego pide, por lotes, los datos de los estudiantes y los títulos. */
    public PaginaSupervisionResponse consultar(EstadoSupervision estado, int page, int size, String sort) {
        PageRequest solicitud = pagina(page, size, sort);
        // El filtro y la etiqueta usan el mismo instante, incluso en el límite del vencimiento.
        LocalDateTime ahora = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
        var resultado = lectura.execute(tx -> prestamos.supervisar(estado == null ? null : estado.name(), ahora, solicitud));
        if (resultado.isEmpty()) {
            return new PaginaSupervisionResponse(List.of(), resultado.getNumber(), resultado.getSize(),
                resultado.getTotalElements(), resultado.getTotalPages(), false);
        }

        // Solo los ids de esta página: una llamada por servicio, sin bloquear escrituras de préstamos.
        var estudiantes = usuarios.resumenes(resultado.getContent().stream()
            .map(PrestamoSupervisadoResponse.Fila::usuarioId).distinct().toList());
        var titulos = catalogo.titulos(resultado.getContent().stream()
            .map(PrestamoSupervisadoResponse.Fila::libroId).distinct().toList());
        var contenido = resultado.getContent().stream()
            .map(fila -> fila.conDatos(estudiantes.get(fila.usuarioId()), titulos.de(fila.libroId()), ahora))
            .toList();
        boolean incompletos = !titulos.completos() || contenido.stream().anyMatch(fila ->
            fila.estudianteNombre() == null || fila.estudianteEmail() == null || fila.titulo() == null);
        return new PaginaSupervisionResponse(contenido, resultado.getNumber(), resultado.getSize(),
            resultado.getTotalElements(), resultado.getTotalPages(), incompletos);
    }

    private PageRequest pagina(int page, int size, String sort) {
        if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE || sort == null) {
            throw new ConsultaInvalidaException();
        }
        String[] partes = sort.split(",", -1);
        if (partes.length != 2 || !FECHAS_ORDENABLES.contains(partes[0]) ||
                !(partes[1].equals("asc") || partes[1].equals("desc"))) {
            throw new ConsultaInvalidaException();
        }
        return PageRequest.of(page, size, Sort.by(Sort.Direction.fromString(partes[1]), partes[0])
            .and(Sort.by("id")));
    }

    static class ConsultaInvalidaException extends RuntimeException {}
}
