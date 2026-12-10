package com.biblioteca.performance;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class Inicio127Test {
 @Test void distingueLasFasesRealesDelMonitor() {
  assertEquals("Antes",Inicio127.normalizarFase("Antes\r\n"));
  assertEquals("Durante",Inicio127.normalizarFase("Durante"));
  assertEquals("Recuperacion",Inicio127.normalizarFase("Recuperacion"));
 }
 @Test void unaLecturaParcialNoSeConfundeConRecuperacion() {
  assertEquals("Transicion",Inicio127.normalizarFase(""));
  assertEquals("Transicion",Inicio127.normalizarFase("Recuper"));
 }
}
