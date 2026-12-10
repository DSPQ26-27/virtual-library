package com.biblioteca.prestamos.estadistica;

import com.biblioteca.prestamos.catalogo.CatalogoRemoto;
import com.biblioteca.prestamos.prestamo.PrestamoRepository;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Cálculo de las estadísticas (US16) con consultas agregadas de solo lectura. */
@Service
public class EstadisticasService {
    private final PrestamoRepository prestamos;
    private final CatalogoRemoto catalogo;
    private final TransactionTemplate lectura;

    public EstadisticasService(PrestamoRepository prestamos, CatalogoRemoto catalogo,
            PlatformTransactionManager transacciones) {
        this.prestamos = prestamos; this.catalogo = catalogo;
        lectura = new TransactionTemplate(transacciones); lectura.setReadOnly(true);
    }

    /**
     * Préstamos activos (dentro de plazo) y vencidos, contados en una sola consulta con el mismo instante.
     */
    public ResumenEstadisticasResponse resumen() {
        var ahora = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
        return lectura.execute(tx -> prestamos.resumenEstadisticas(ahora));
    }

    /**
     * Ranking histórico de los diez libros más prestados. Los títulos se piden a Catálogo en un lote;
     * si no responde, el ranking se devuelve igual, sin títulos y con {@code datosIncompletos=true}.
     */
    public LibrosMasPrestadosResponse librosMasPrestados() {
        var filas = lectura.execute(tx -> prestamos.librosMasPrestados(PageRequest.of(0, 10)));
        if (filas.isEmpty()) return new LibrosMasPrestadosResponse(List.of(), false);
        // La consulta local ya ha terminado: una llamada por lote, fuera de la transacción.
        var titulos = catalogo.titulos(filas.stream().map(LibrosMasPrestadosResponse.Fila::libroId).toList());
        var libros = filas.stream().map(f -> new LibrosMasPrestadosResponse.Libro(
            f.libroId(), titulos.de(f.libroId()), f.totalPrestamos())).toList();
        return new LibrosMasPrestadosResponse(libros,
            !titulos.completos() || libros.stream().anyMatch(l -> l.titulo() == null));
    }
}
