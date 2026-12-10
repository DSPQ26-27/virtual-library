package com.biblioteca.performance;
import java.nio.file.*;
import java.time.Instant;
final class Inicio127 {
 static void marcar() {
  String salida=System.getenv("PERF127_SALIDA");
  if(salida==null) return;
  try { Files.writeString(Path.of(salida,"inicio.tmp"),"{\"inicio\":\""+Instant.now()+"\"}"); Files.move(Path.of(salida,"inicio.tmp"),Path.of(salida,"inicio.json"),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING); }
  catch(Exception e) {throw new IllegalStateException("No se pudo sincronizar el monitor",e);}
 }
 static String normalizarFase(String valor) { String f=valor.trim(); return java.util.Set.of("Antes","Durante","Recuperacion").contains(f)?f:"Transicion"; }
 static String fase() {
  try { String f=Files.readString(Path.of(System.getenv("PERF127_SALIDA"),"fase.txt")).trim();
   return normalizarFase(f);
  } catch(Exception e) {return "Transicion";}
 }
}
