package com.biblioteca.usuarios.admin;

import com.biblioteca.usuarios.usuario.*;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AdministracionUsuariosServiceUnitTests {
    @Mock UsuarioRepository usuarios;
    AdministracionUsuariosService servicio;
    Usuario admin, alumno;

    @BeforeEach void preparar() {
        servicio = new AdministracionUsuariosService(usuarios);
        admin = cuenta(1, "ADMINISTRADOR"); alumno = cuenta(2, "ESTUDIANTE");
    }
    private Usuario cuenta(long id, String rol) {
        Usuario u = new Usuario(); ReflectionTestUtils.setField(u, "id", id);
        u.setNombre("Cuenta " + id); u.setEmail(id + "@example.com"); u.setPasswordHash("hash-preservado"); u.setRol(rol);
        return u;
    }
    private void bloquear() { when(usuarios.bloquearPorIds(List.of(1L, 2L))).thenReturn(List.of(admin, alumno)); }

    @Test void buscarNormalizaElTextoYElRolDeLaRespuesta() {
        when(usuarios.findById(1L)).thenReturn(Optional.of(admin));
        when(usuarios.buscarAdministracion(eq("ana%_"), any())).thenReturn(new PageImpl<>(List.of(alumno)));
        var pagina = servicio.listar(1, " ANA%_ ", 0, 20);
        assertEquals("STUDENT", pagina.getContent().getFirst().rol());
        assertEquals(2L, pagina.getContent().getFirst().id());
    }

    @Test void paginacionYTextoNoValidosSeRechazanAntesDeBuscar() {
        when(usuarios.findById(1L)).thenReturn(Optional.of(admin));
        for (int[] limite : new int[][]{{-1, 20}, {0, 0}, {0, 101}, {Integer.MAX_VALUE, 20}})
            assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> servicio.listar(1, "", limite[0], limite[1])).getStatusCode());
        assertThrows(ResponseStatusException.class, () -> servicio.listar(1, "x".repeat(255), 0, 20));
        verify(usuarios, never()).buscarAdministracion(any(), any());
    }

    @Test void activarYDesactivarConservaIdentidadRolYCredenciales() {
        bloquear();
        assertFalse(servicio.estado(1, 2, false).activo());
        assertTrue(servicio.estado(1, 2, true).activo());
        assertEquals(2L, alumno.getId()); assertEquals("ESTUDIANTE", alumno.getRol());
        assertEquals("hash-preservado", alumno.getPasswordHash());
    }

    @ParameterizedTest
    @CsvSource({"STUDENT,STUDENT", "estudiante,STUDENT", "LIBRARIAN,LIBRARIAN", "bibliotecario,LIBRARIAN", "ADMIN,ADMIN", "administrador,ADMIN"})
    void asignaRolesAdmitidosYNormalizaSusEquivalencias(String entrada, String esperado) {
        bloquear();
        assertEquals(esperado, servicio.rol(1, 2, entrada).rol());
        assertEquals(esperado, alumno.getRol());
    }

    @Test void rolDesconocidoNoModificaLaCuenta() {
        bloquear();
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
            () -> servicio.rol(1, 2, "ROOT")).getStatusCode());
        assertEquals("ESTUDIANTE", alumno.getRol());
    }

    @Test void proteccionPropiaPermiteSoloCambiosQueConservenLaCuentaAdministradora() {
        when(usuarios.bloquearPorIds(List.of(1L, 1L))).thenReturn(List.of(admin));
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
            () -> servicio.estado(1, 1, false)).getStatusCode());
        for (String rol : List.of("STUDENT", "LIBRARIAN"))
            assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> servicio.rol(1, 1, rol)).getStatusCode());
        assertTrue(servicio.estado(1, 1, true).activo());
        assertEquals("ADMIN", servicio.rol(1, 1, "ADMIN").rol());
    }

    @Test void cuentaInexistenteDevuelve404() {
        when(usuarios.bloquearPorIds(List.of(1L, 99L))).thenReturn(List.of(admin));
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class,
            () -> servicio.estado(1, 99, false)).getStatusCode());
    }

    @Test void unJwtAntiguoNoSustituyeElEstadoYRolActualesDelAdministrador() {
        for (Usuario actor : List.of(cuenta(1, "STUDENT"), cuenta(1, "ADMIN"))) {
            if (actor.getRol().equals("ADMIN")) actor.setActivo(false);
            when(usuarios.bloquearPorIds(List.of(1L, 2L))).thenReturn(List.of(actor, alumno));
            assertThrows(AccessDeniedException.class, () -> servicio.rol(1, 2, "ADMIN"));
        }
        when(usuarios.findById(1L)).thenReturn(Optional.empty());
        assertThrows(AccessDeniedException.class, () -> servicio.listar(1, "", 0, 20));
        assertEquals("ESTUDIANTE", alumno.getRol());
    }
}
