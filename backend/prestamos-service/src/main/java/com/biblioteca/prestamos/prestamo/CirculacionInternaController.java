package com.biblioteca.prestamos.prestamo;

import com.biblioteca.prestamos.prestamo.CirculacionService.EstadoCirculacion;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * API interna de circulación que usa Catálogo (§4.5, protegida con X-Internal-Token).
 * <ul>
 *   <li>{@code PUT /internal/ejemplares/{id}} {libroId, activo, estado?, codigo?}: alta, reactivación, retirada y
 *       estado manual, idempotente. 409 si se retira o se marca DISPONIBLE con un préstamo activo.</li>
 *   <li>{@code PUT /internal/libros/{id}/retirada}: el libro deja de prestarse en todas sus copias.</li>
 * </ul>
 */
@Hidden
@RestController
public class CirculacionInternaController {

    private final CirculacionService circulacion;

    public CirculacionInternaController(CirculacionService circulacion) {
        this.circulacion = circulacion;
    }

    public record Datos(@NotNull @Positive Long libroId, @NotNull Boolean activo,
                        @Pattern(regexp = "DISPONIBLE|PRESTADO") String estado,
                        @Size(max = 50) String codigo) {}

    /** Alta, reactivación, retirada o estado manual de una copia (idempotente). */
    @PutMapping("/internal/ejemplares/{id}")
    public EstadoCirculacion actualizar(@PathVariable @Positive long id, @Valid @RequestBody Datos datos) {
        if (id <= 0) throw new IllegalArgumentException("Identificador no válido");
        return circulacion.actualizarEjemplar(id, datos.libroId(), datos.activo(), datos.estado(), datos.codigo());
    }

    /** Retira de la circulación todas las copias de un libro y devuelve cuántas eran. */
    @PutMapping("/internal/libros/{id}/retirada")
    public Map<String, Integer> retirarLibro(@PathVariable long id) {
        if (id <= 0) throw new IllegalArgumentException("Identificador no válido");
        return Map.of("ejemplares", circulacion.retirarLibro(id));
    }

    /** Cambio incompatible con un préstamo activo: 409 con su código. */
    @ExceptionHandler(CirculacionConflictoException.class)
    public ResponseEntity<ProblemDetail> conflicto(CirculacionConflictoException ex) {
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
        problema.setTitle("Conflicto");
        problema.setProperty("codigo", ex.getCodigo());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problema);
    }

    /** Datos o identificadores no válidos: 400 {@code DATOS_NO_VALIDOS}. */
    @ExceptionHandler({MethodArgumentNotValidException.class, HandlerMethodValidationException.class,
        HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class,
        IllegalArgumentException.class})
    public ResponseEntity<ProblemDetail> datosNoValidos(Exception ex) {
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Datos no válidos.");
        problema.setTitle("Petición no válida");
        problema.setProperty("codigo", "DATOS_NO_VALIDOS");
        problema.setInstance(URI.create("/internal"));
        return ResponseEntity.badRequest().body(problema);
    }
}
