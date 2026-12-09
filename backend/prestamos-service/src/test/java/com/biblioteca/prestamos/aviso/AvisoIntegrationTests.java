package com.biblioteca.prestamos.aviso;

import com.biblioteca.prestamos.espera.*;
import com.biblioteca.prestamos.prestamo.*;
import com.biblioteca.prestamos.pruebas.CirculacionDePrueba;
import com.biblioteca.prestamos.usuarios.*;
import jakarta.persistence.EntityManager;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class AvisoIntegrationTests {
    static final LocalDateTime AHORA = LocalDateTime.of(2090, 1, 1, 12, 0);
    @Autowired AvisoRepository avisos;
    @Autowired AvisoService generacion;
    @Autowired PrestamoService servicio;
    @Autowired PrestamoRepository prestamos;
    @Autowired SolicitudEsperaService espera;
    @Autowired SolicitudEsperaRepository solicitudes;
    @Autowired CirculacionDePrueba datos;
    @Autowired UsuariosFalsos usuarios;
    @Autowired EntityManager em;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transacciones;

    private Prestamo nuevo() {
        long libro = datos.libro("Libro de avisos", "AV-" + UUID.randomUUID()).id();
        long id = servicio.prestar(usuarios.estudiante().id(), libro).id();
        return prestamos.findById(id).orElseThrow();
    }
    private List<Aviso> de(Prestamo p) {
        return avisos.findAll().stream().filter(a -> a.getPrestamoId().equals(p.getId())).toList();
    }
    private Prestamo vencer(Prestamo p, LocalDateTime fecha) {
        em.flush(); jdbc.update("UPDATE prestamos SET fecha_vencimiento = ? WHERE id = ?", fecha, p.getId());
        em.clear(); return prestamos.findById(p.getId()).orElseThrow();
    }

    @Test void elPrestamoGeneraUnAvisoPersistenteNoLeidoYConservaSuLecturaAlRepetirElEvento() {
        Prestamo p = nuevo();
        Aviso aviso = de(p).getFirst();
        assertEquals(1, de(p).size());
        assertEquals(p.getUsuarioId(), aviso.getDestinatarioId());
        assertEquals(TipoAviso.PRESTAMO_REALIZADO, aviso.getTipo());
        assertTrue(aviso.getMensaje().contains(p.getEjemplar().getCodigo()));
        assertNotNull(aviso.getFecha()); assertFalse(aviso.isLeido());
        aviso.marcarLeido(); em.flush(); em.clear();
        assertFalse(generacion.registrar(prestamos.findById(p.getId()).orElseThrow(), TipoAviso.PRESTAMO_REALIZADO));
        Aviso releido = avisos.findById(aviso.getId()).orElseThrow();
        assertTrue(releido.isLeido()); assertEquals(aviso.getMensaje(), releido.getMensaje());
        assertEquals(1, de(p).size());
    }

    @Test void laBaseDeDatosImpideDosAvisosParaLaMismaClaveDeEvento() {
        Prestamo p = nuevo();
        assertThrows(DataIntegrityViolationException.class,
            () -> avisos.saveAndFlush(new Aviso(p, TipoAviso.PRESTAMO_REALIZADO, "Duplicado", AHORA)));
    }

    @Test void devolverGeneraSoloUnAvisoParaElPropietario() {
        Prestamo p = nuevo();
        servicio.devolver(p.getUsuarioId(), p.getId());
        assertThrows(PrestamoYaDevueltoException.class, () -> servicio.devolver(p.getUsuarioId(), p.getId()));
        assertEquals(List.of(TipoAviso.PRESTAMO_REALIZADO, TipoAviso.DEVOLUCION_REALIZADA),
            de(p).stream().map(Aviso::getTipo).sorted().toList());
        assertTrue(de(p).stream().allMatch(a -> a.getDestinatarioId().equals(p.getUsuarioId())));
    }

    @Test void fifoNotificaPrestamoYDisponibilidadSoloAlEstudianteAlQueAsignaLaReserva() {
        Prestamo anterior = nuevo();
        long libro = anterior.getEjemplar().getLibroId();
        var inactivo = usuarios.estudiante(); var primero = usuarios.estudiante(); var segundo = usuarios.estudiante();
        espera.apuntarse(inactivo.id(), libro);
        var asignada = espera.apuntarse(primero.id(), libro);
        var pendiente = espera.apuntarse(segundo.id(), libro);
        usuarios.desactivar(inactivo.id());
        servicio.devolver(anterior.getUsuarioId(), anterior.getId());
        Prestamo nuevo = prestamos.findById(prestamos.listarPropios(primero.id()).getFirst().id()).orElseThrow();
        assertEquals(List.of(TipoAviso.PRESTAMO_REALIZADO, TipoAviso.RESERVA_DISPONIBLE),
            de(nuevo).stream().map(Aviso::getTipo).sorted().toList());
        assertTrue(de(nuevo).stream().allMatch(a -> a.getDestinatarioId().equals(primero.id())));
        assertFalse(generacion.registrar(nuevo, TipoAviso.RESERVA_DISPONIBLE));
        assertTrue(avisos.findAll().stream().noneMatch(a -> a.getDestinatarioId().equals(inactivo.id()) || a.getDestinatarioId().equals(segundo.id())));
        assertEquals(EstadoSolicitudEspera.ASIGNADA, solicitudes.findById(asignada.id()).orElseThrow().getEstado());
        assertEquals(EstadoSolicitudEspera.PENDIENTE, solicitudes.findById(pendiente.id()).orElseThrow().getEstado());
    }

    @Test void unPrestamoRechazadoNoGeneraAvisos() {
        Prestamo p = nuevo(); long antes = avisos.count();
        assertThrows(SinEjemplaresDisponiblesException.class,
            () -> servicio.prestar(usuarios.estudiante().id(), p.getEjemplar().getLibroId()));
        assertEquals(antes, avisos.count());
    }

    @Test void vencimientosSoloIncluyeActivosFuturosDentroDeTresDiasYNoDuplicaAlRepetirse() {
        Prestamo vencido = vencer(nuevo(), AHORA.minusSeconds(1));
        Prestamo limite = vencer(nuevo(), AHORA);
        Prestamo proximo = vencer(nuevo(), AHORA.plusSeconds(1));
        Prestamo ultimo = vencer(nuevo(), AHORA.plusDays(3));
        Prestamo lejano = vencer(nuevo(), AHORA.plusDays(3).plusSeconds(1));
        Prestamo devuelto = vencer(nuevo(), AHORA.plusDays(1));
        servicio.devolver(devuelto.getUsuarioId(), devuelto.getId());
        Prestamo cancelado = vencer(nuevo(), AHORA.plusDays(1));
        jdbc.update("UPDATE prestamos SET estado = 'CANCELADO' WHERE id = ?", cancelado.getId()); em.clear();
        assertEquals(2, generacion.generarVencimientos(AHORA));
        assertEquals(0, generacion.generarVencimientos(AHORA));
        for (Prestamo p : List.of(proximo, ultimo))
            assertEquals(1, de(p).stream().filter(a -> a.getTipo() == TipoAviso.VENCIMIENTO_PROXIMO).count());
        for (Prestamo p : List.of(vencido, limite, lejano, devuelto, cancelado))
            assertTrue(de(p).stream().noneMatch(a -> a.getTipo() == TipoAviso.VENCIMIENTO_PROXIMO));
    }

    @Test void renovarPermiteOtroAvisoParaElNuevoVencimientoSinBorrarElAnterior() {
        Prestamo p = vencer(nuevo(), AHORA.plusDays(1));
        assertEquals(1, generacion.generarVencimientos(AHORA));
        de(p).stream().filter(a -> a.getTipo() == TipoAviso.VENCIMIENTO_PROXIMO).findFirst().orElseThrow().marcarLeido();
        servicio.renovar(p.getUsuarioId(), p.getId());
        assertEquals(0, generacion.generarVencimientos(AHORA));
        assertEquals(1, generacion.generarVencimientos(AHORA.plusDays(30)));
        assertEquals(0, generacion.generarVencimientos(AHORA.plusDays(30)));
        var avisosVencimiento = de(p).stream().filter(a -> a.getTipo() == TipoAviso.VENCIMIENTO_PROXIMO).toList();
        assertEquals(2, avisosVencimiento.size());
        assertEquals(2, avisosVencimiento.stream().map(Aviso::getClaveEvento).distinct().count());
        assertEquals(1, avisosVencimiento.stream().filter(Aviso::isLeido).count());
    }

    @Test @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void revertirLaOperacionEliminaSusAvisosYConservaElEjemplarDisponible() {
        long libro = datos.libro("Rollback de avisos", "AV-" + UUID.randomUUID()).id();
        var propietario = usuarios.estudiante();
        try {
            var fallo = assertThrows(IllegalStateException.class, () -> new TransactionTemplate(transacciones).executeWithoutResult(tx -> {
                long id = servicio.prestar(propietario.id(), libro).id();
                assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM avisos WHERE prestamo_id = ?", Integer.class, id));
                throw new IllegalStateException("Revertir la operación de prueba");
            }));
            assertEquals("Revertir la operación de prueba", fallo.getMessage());
            assertEquals(0, prestamos.countByUsuarioIdAndEstado(propietario.id(), EstadoPrestamo.ACTIVO));
            assertTrue(avisos.findAll().stream().noneMatch(a -> a.getDestinatarioId().equals(propietario.id())));
            assertEquals("DISPONIBLE", datos.estado(datos.copias(libro).getFirst()));
        } finally { datos.borrar(libro); }
    }
}
