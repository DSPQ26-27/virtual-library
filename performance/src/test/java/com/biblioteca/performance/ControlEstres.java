package com.biblioteca.performance;

import java.util.*;
import java.util.function.LongSupplier;

/** Usuarios continuos; los intervalos agrupan metricas, no detienen la subida. No hace HTTP. */
final class ControlEstres {
    static final int CUENTAS_PREPARADAS=2000, USUARIOS_POR_SEGUNDO=1;
    static final int CALENTAMIENTO=60, INTERVALO=120, REVISION=30;
    private final int duracion;
    private final LongSupplier reloj;
    private final Map<String, Map<String, Muestras>> etapas = new LinkedHashMap<>();
    private final Map<String, Integer> repeticiones = new HashMap<>(), anteriores = new HashMap<>();
    private long inicio, ultimaRevision, fin;
    private String etapaRevisada = "";
    private int activos, maximoActivos, admitidos;
    private String motivoInvalidez;
    private Map<String,Object> primeraRespuestaFallida;
    private final Map<String,Integer> maximosPorEtapa=new HashMap<>();
    private boolean parada;
    private Map<String, Object> primero, degradacion;

    ControlEstres(int duracion) { this(duracion, System::nanoTime); }
    ControlEstres(int duracion, LongSupplier reloj) {
        if (duracion < 180 || duracion > 1800) throw new IllegalArgumentException("El estres dura entre 180 y 1800 segundos como maximo.");
        this.duracion = duracion; this.reloj = reloj;
    }
    synchronized void iniciar() { inicio = reloj.getAsLong(); }
    int duracionTotal() { return duracion; }
    private long segundos(long instante) { return Math.max(0, (instante-inicio)/1_000_000_000); }
    private int intervalo(long instante) {
        long tiempo=segundos(instante);
        if (tiempo<CALENTAMIENTO) return 0;
        return tiempo>=duracion ? -1 : (int)(tiempo-CALENTAMIENTO)/INTERVALO+1;
    }
    synchronized String fase() {
        int n=intervalo(reloj.getAsLong());
        return n==0 ? "Calentamiento" : n<0 || parada ? "Finalizacion" : nombre(n);
    }
    private static String nombre(int n) { return "Intervalo-%03d".formatted(n); }
    private int usuariosPrevistos(long segundos) { return (int)Math.min(duracion,segundos+1)*USUARIOS_POR_SEGUNDO; }
    synchronized boolean continuar() {
        if (!parada && segundos(reloj.getAsLong()) >= duracionTotal()) { parada=true; fin=reloj.getAsLong(); }
        return !parada;
    }
    synchronized boolean admitir() {
        if (!continuar()) return false;
        admitidos++;
        maximoActivos = Math.max(maximoActivos, ++activos);
        return true;
    }
    synchronized void salir() { activos--; }
    synchronized int activos() { return activos; }
    synchronized void datosAgotados() { motivoInvalidez="Se agotaron las cuentas elegibles"; parada=true; fin=reloj.getAsLong(); }

    synchronized void registrar(String operacion, long comienzo, int ms, int codigo, boolean fallo) {
        int n = intervalo(comienzo);
        if (fallo && primeraRespuestaFallida==null) primeraRespuestaFallida=Map.of("operacion",operacion,"codigoHttp",codigo,"ms",ms,"segundosDesdeInicio",segundos(comienzo));
        if (n <= 0 || (parada && comienzo >= fin)) return;
        maximosPorEtapa.merge(nombre(n),activos,Math::max);
        var muestras = etapas.computeIfAbsent(nombre(n), k -> new LinkedHashMap<>())
            .computeIfAbsent(operacion, k -> new Muestras());
        muestras.tiempos.add(ms);
        if (fallo) muestras.errores.merge(codigo==0 ? "Transporte/timeout" : codigo>=400 ? "HTTP " + codigo : "Comprobacion de respuesta", 1, Integer::sum);
    }

    synchronized void revisar() {
        if (!continuar()) return;
        if (admitidos>=10 && activos==0) {
            motivoInvalidez="Los usuarios han interrumpido sus recorridos: no se puede mantener la carga prevista";
            parada=true; fin=reloj.getAsLong(); return;
        }
        long ahora = segundos(reloj.getAsLong());
        String fase = fase();
        if (!fase.equals(etapaRevisada)) {
            etapaRevisada=fase; ultimaRevision=ahora; repeticiones.clear(); anteriores.clear();
            System.out.println("Estres: " + fase + "; usuarios trabajando: " + activos);
        }
        if (!fase.startsWith("Intervalo-") || ahora-ultimaRevision < REVISION) return;
        ultimaRevision=ahora;
        for (var entrada : etapas.getOrDefault(fase, Map.of()).entrySet()) {
            var m = entrada.getValue();
            for (String metrica : List.of("p95Ms", "p99Ms", "erroresPorcentaje")) {
                int minimo = metrica.equals("p95Ms") ? 50 : 100;
                double limite = metrica.equals("p95Ms") ? 500 : metrica.equals("p99Ms") ? 1000 : 1;
                double valor = metrica.equals("erroresPorcentaje") ? m.porcentajeErrores() : m.percentil(metrica.equals("p95Ms") ? 95 : 99);
                String clave=entrada.getKey()+":"+metrica;
                if (m.tiempos.size() < minimo || valor < limite) { repeticiones.remove(clave); anteriores.remove(clave); continue; }
                var hallazgo = new LinkedHashMap<String, Object>();
                hallazgo.put("etapa", fase); hallazgo.put("usuariosObjetivo", usuariosPrevistos(ahora));
                hallazgo.put("usuariosTrabajando", activos); hallazgo.put("segundosDesdeInicio", ahora);
                hallazgo.put("operacion", entrada.getKey()); hallazgo.put("metrica", metrica);
                hallazgo.put("valor", valor); hallazgo.put("limite", limite); hallazgo.put("muestras", m.tiempos.size());
                if (primero==null) primero=hallazgo;
                // Exigir nuevas muestras y dos revisiones seguidas, separadas por 30 s.
                if (m.tiempos.size() <= anteriores.getOrDefault(clave, 0)) continue;
                anteriores.put(clave, m.tiempos.size());
                if (repeticiones.merge(clave, 1, Integer::sum) >= 2) {
                    degradacion=hallazgo; parada=true; fin=reloj.getAsLong();
                    System.out.println("Degradacion confirmada: " + hallazgo);
                    return;
                }
            }
        }
    }

    synchronized Map<String, Object> resumen() {
        var resultado = new LinkedHashMap<String, Object>();
        resultado.put("modelo", "usuarios-continuos"); resultado.put("usuariosPorSegundo",USUARIOS_POR_SEGUNDO);
        resultado.put("duracionMaximaSegundos",duracion); resultado.put("segundosPorIntervalo",INTERVALO);
        resultado.put("cuentasPreparadas",CUENTAS_PREPARADAS);
        resultado.put("calentamientoSegundos", CALENTAMIENTO); resultado.put("usuariosMaximosReales", maximoActivos);
        resultado.put("estado", motivoInvalidez!=null ? "invalida" : degradacion==null ? "limite-no-encontrado" : "degradacion-detectada");
        resultado.put("motivoInvalidez",motivoInvalidez); resultado.put("primeraRespuestaFallida",primeraRespuestaFallida);
        resultado.put("primerIncumplimiento", primero); resultado.put("degradacionConfirmada", degradacion);
        var filas = new ArrayList<Map<String, Object>>();
        int desde=CALENTAMIENTO;
        long cierre=segundos(fin==0 ? reloj.getAsLong() : fin);
        for (int n=1; desde<cierre; n++) {
            int tramo=INTERVALO;
            var operaciones=etapas.get(nombre(n));
            if (operaciones!=null) {
                var total=new Muestras();
                var detalle=new LinkedHashMap<String, Object>();
                operaciones.forEach((op,m) -> { detalle.put(op,m.resumen()); total.tiempos.addAll(m.tiempos); m.errores.forEach((tipo,c) -> total.errores.merge(tipo,c,Integer::sum)); });
                var fila=new LinkedHashMap<>(total.resumen());
                fila.put("etapa",nombre(n)); fila.put("usuariosObjetivo",usuariosPrevistos(Math.min(desde+tramo,cierre))); fila.put("usuariosMaximosReales",maximosPorEtapa.getOrDefault(nombre(n),0));
                fila.put("segundos",Math.max(1,Math.min(tramo,cierre-desde)));
                fila.put("peticionesPorSegundo", total.tiempos.size()/(double)(long)fila.get("segundos"));
                fila.put("operaciones",detalle); filas.add(fila);
            }
            desde+=tramo;
        }
        resultado.put("etapas",filas);
        return resultado;
    }

    private static class Muestras {
        final List<Integer> tiempos = new ArrayList<>();
        final Map<String, Integer> errores = new LinkedHashMap<>();
        int fallos() { return errores.values().stream().mapToInt(Integer::intValue).sum(); }
        double porcentajeErrores() { return tiempos.isEmpty() ? 0 : 100.0*fallos()/tiempos.size(); }
        int percentil(int p) {
            if (tiempos.isEmpty()) return 0;
            var ordenados=new ArrayList<>(tiempos); Collections.sort(ordenados);
            return ordenados.get((int)Math.ceil(p*ordenados.size()/100.0)-1);
        }
        Map<String, Object> resumen() {
            return Map.of("peticiones",tiempos.size(),"errores",fallos(),"erroresPorcentaje",porcentajeErrores(),
                "p95Ms",percentil(95),"p99Ms",percentil(99),"tiposError",new LinkedHashMap<>(errores),
                "muestrasSuficientesP95",tiempos.size()>=50,"muestrasSuficientesP99YErrores",tiempos.size()>=100);
        }
    }
}
