package com.biblioteca.prestamos.espera;

import com.biblioteca.prestamos.prestamo.*;
import com.biblioteca.prestamos.pruebas.CirculacionDePrueba;
import com.biblioteca.prestamos.usuarios.EstadoUsuario;
import com.biblioteca.prestamos.usuarios.UsuariosFalsos;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ConsultasEstudianteIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired UsuariosFalsos usuarios;
    @Autowired CirculacionDePrueba datos;
    @Autowired EjemplarCirculacionRepository copias;
    @Autowired PrestamoRepository prestamos;
    @Autowired SolicitudEsperaRepository solicitudes;

    private EstadoUsuario estudiante() {
        return usuarios.estudiante();
    }

    @Test
    void ambasConsultasUsanLaSesionAunqueSeEnvieElIdDeOtroUsuario() throws Exception {
        EstadoUsuario propio = estudiante();
        EstadoUsuario otro = estudiante();
        long libro = datos.libro("Prueba consultas").id();
        for (EstadoUsuario usuario : new EstadoUsuario[]{propio, otro}) {
            long ejemplar = datos.copia(libro, UUID.randomUUID().toString());
            datos.marcarPrestada(ejemplar);
            prestamos.saveAndFlush(new Prestamo(copias.findById(ejemplar).orElseThrow(), usuario.id()));
            solicitudes.saveAndFlush(new SolicitudEspera(libro, usuario.id()));
        }
        Long prestamoPropio = prestamos.listarPropios(propio.id()).get(0).id();
        Long solicitudPropia = solicitudes.findByUsuarioIdOrderByFechaSolicitudAscIdAsc(propio.id()).get(0).getId();

        mvc.perform(get("/api/prestamos/mios").param("usuarioId", String.valueOf(otro.id()))
                .cookie(usuarios.sesion(propio)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.activos.length()").value(1))
                .andExpect(jsonPath("$.activos[0].id").value(prestamoPropio))
                .andExpect(jsonPath("$.historial.length()").value(0));
        mvc.perform(get("/api/espera/mias").param("usuarioId", String.valueOf(otro.id()))
                .cookie(usuarios.sesion(propio)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(solicitudPropia));
    }
}
