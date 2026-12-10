package com.biblioteca.performance;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.jupiter.api.Assertions.*;

class ControlEstresTest {
    private final AtomicLong reloj=new AtomicLong();
    private final ControlEstres control=new ControlEstres(1800,reloj::get);
    private void segundo(int n) { reloj.set(n*1_000_000_000L); }
    private void muestras(String operacion,int cantidad,int ms,int codigo,boolean fallo) {
        for (int i=0;i<cantidad;i++) control.registrar(operacion,reloj.get(),ms,codigo,fallo);
    }

    @Test void elPerfilRealDeGatlingAnadeUnUsuarioPorSegundoSinMesetas() {
        var perfil=assertInstanceOf(io.gatling.core.controller.inject.open.ConstantRateOpenInjection.class,
            EstresSimulation.llegadaContinua(1800).asScala());
        assertEquals(1.0,perfil.rate()); assertEquals(1800,perfil.users());
        assertEquals(1800,perfil.duration().toSeconds());
        assertTrue(ControlEstres.CUENTAS_PREPARADAS>=perfil.users());
    }

    @Test void renuevaLaSesionAntesDeSuCaducidadYConMargenParaTerminar() {
        long minutos25=java.time.Duration.ofMinutes(25).toNanos();
        assertFalse(EstresSimulation.renovarSesion(minutos25-1));
        assertTrue(EstresSimulation.renovarSesion(minutos25));
        assertTrue(EstresSimulation.renovarSesion(java.time.Duration.ofMinutes(29).toNanos()));
    }

    @Test void losUsuariosPermanecenMientrasSeIncorporanMas() {
        control.iniciar();
        for(int i=0;i<10;i++) assertTrue(control.admitir());
        assertEquals("Calentamiento",control.fase());
        segundo(60); assertEquals("Intervalo-001",control.fase());
        segundo(180); assertEquals("Intervalo-002",control.fase());
        assertEquals(10,control.activos()); // No se retiran los diez anteriores.
        for(int i=0;i<15;i++) assertTrue(control.admitir());
        assertEquals(25,control.activos());
        segundo(control.duracionTotal()); assertFalse(control.continuar());
        assertFalse(control.admitir());
        assertEquals(25,control.activos()); // Pueden terminar y liberar su cuenta.
        for(int i=0;i<25;i++) control.salir();
        assertEquals(0,control.activos());
    }

    @Test void unPicoAisladoConPocasMuestrasNoConfirmaUnLimite() {
        control.iniciar(); segundo(60); control.revisar();
        muestras("Renovar",53,30,200,false); muestras("Renovar",1,1100,200,false);
        segundo(90); control.revisar(); segundo(120); control.revisar();
        assertTrue(control.continuar());
        assertNull(control.resumen().get("degradacionConfirmada"));
    }

    @Test void confirmaLatenciaRepetidaConMuestrasNuevasYRegistraLaPrimeraOperacion() {
        control.iniciar(); segundo(60); control.revisar();
        muestras("Buscar",100,600,200,false);
        segundo(90); control.revisar(); assertTrue(control.continuar());
        muestras("Buscar",100,600,200,false);
        segundo(120); control.revisar(); assertFalse(control.continuar());
        var hallazgo=(Map<?,?>)control.resumen().get("degradacionConfirmada");
        assertEquals("Buscar",hallazgo.get("operacion"));
        assertEquals("p95Ms",hallazgo.get("metrica"));
        assertEquals(121,hallazgo.get("usuariosObjetivo"));
        assertNotNull(control.resumen().get("primerIncumplimiento"));
    }

    @Test void noConfirmaDosVecesLaMismaMuestraNiArrastraLaRachaEntreEtapas() {
        control.iniciar(); segundo(60); control.revisar(); muestras("Buscar",100,600,200,false);
        segundo(90); control.revisar(); segundo(120); control.revisar(); assertTrue(control.continuar());
        segundo(180); control.revisar(); muestras("Buscar",100,600,200,false);
        segundo(210); control.revisar(); assertTrue(control.continuar());
    }

    @Test void conservaErroresHttpTimeoutsYPeticionesPorSegundo() {
        control.iniciar(); segundo(60); control.revisar();
        muestras("Prestar",99,20,201,false); muestras("Prestar",1,30,503,true);
        muestras("Detalle",1,15000,0,true);
        segundo(90);
        var etapas=(List<?>)control.resumen().get("etapas");
        var etapa=(Map<?,?>)etapas.getFirst();
        assertEquals(101,etapa.get("peticiones")); assertEquals(2,etapa.get("errores"));
        assertEquals(101/30.0,(Double)etapa.get("peticionesPorSegundo"),0.0001);
        var operaciones=(Map<?,?>)etapa.get("operaciones");
        assertEquals(Map.of("HTTP 503",1),((Map<?,?>)operaciones.get("Prestar")).get("tiposError"));
        assertEquals(Map.of("Transporte/timeout",1),((Map<?,?>)operaciones.get("Detalle")).get("tiposError"));
    }

    @Test void detectaErroresRepetidosAunqueLasRespuestasSeanRapidas() {
        control.iniciar(); segundo(60); control.revisar();
        muestras("Prestar",95,20,201,false); muestras("Prestar",5,20,503,true);
        segundo(90); control.revisar(); assertTrue(control.continuar());
        muestras("Prestar",95,20,201,false); muestras("Prestar",5,20,503,true);
        segundo(120); control.revisar(); assertFalse(control.continuar());
        var hallazgo=(Map<?,?>)control.resumen().get("degradacionConfirmada");
        assertEquals("erroresPorcentaje",hallazgo.get("metrica"));
        var primera=(Map<?,?>)control.resumen().get("primeraRespuestaFallida");
        assertEquals("Prestar",primera.get("operacion")); assertEquals(503,primera.get("codigoHttp"));
    }

    @Test void perderTodosLosUsuariosInvalidaLaCargaEnVezDeInventarUnLimite() {
        control.iniciar();
        for(int i=0;i<10;i++) { assertTrue(control.admitir()); control.salir(); }
        control.revisar(); assertFalse(control.continuar());
        assertEquals("invalida",control.resumen().get("estado"));
    }

    @Test void unMaximoSinDegradacionNoSePresentaComoCapacidadEncontrada() {
        control.iniciar(); segundo(control.duracionTotal()); assertFalse(control.continuar());
        assertEquals("limite-no-encontrado",control.resumen().get("estado"));
        assertThrows(IllegalArgumentException.class,()->new ControlEstres(30));
    }
}
