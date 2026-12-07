import { test } from "node:test";
import assert from "node:assert/strict";
import { claveCategoria, estiloPortada, hashTexto, tamanoTitulo, tieneCategoria } from "../src/features/catalogo/lib/portadas.js";
import { diasHasta, fechaCorta, plazoPrestamo, sumarDias, textoPlazo } from "../src/shared/lib/fechas.js";

test("la categoría se reconoce sin tildes ni mayúsculas", () => {
  assert.equal(claveCategoria(" Informática "), "informatica");
  assert.equal(tieneCategoria("ECONOMÍA"), true);
  assert.equal(tieneCategoria("Sin clasificar"), false);
  assert.equal(tieneCategoria(null), false);
});

test("cada categoría tiene su color y la portada es estable para el mismo título", () => {
  const a = estiloPortada({ titulo: "Cosmos", categoria: "Ciencias" });
  const b = estiloPortada({ titulo: "Cosmos", categoria: "ciencias" });
  const c = estiloPortada({ titulo: "Cosmos", categoria: "Historia" });
  assert.deepEqual(a, b);
  assert.notEqual(a.color, c.color);
  assert.equal(a.neutra, false);
  assert.ok(a.fondo.endsWith(a.color));
});

test("el título cambia la posición del dibujo, no el color de la categoría", () => {
  const a = estiloPortada({ titulo: "Rayuela", categoria: "Literatura" });
  const b = estiloPortada({ titulo: "Cien años de soledad", categoria: "Literatura" });
  assert.equal(a.color, b.color);
  assert.notEqual(a.posicion, b.posicion);
});

test("sin categoría la portada es neutra", () => {
  const sin = estiloPortada({ titulo: "Libro" });
  assert.equal(sin.neutra, true);
  assert.equal(sin.color, estiloPortada({ titulo: "Otro", categoria: "Sin clasificar" }).color);
  assert.equal(hashTexto("Libro"), hashTexto("Libro"));
});

test("los títulos largos usan una letra más pequeña", () => {
  assert.equal(tamanoTitulo("Ética"), "16cqi");
  assert.equal(tamanoTitulo("El origen de las especies por medio de la selección natural"), "11cqi");
});

test("los plazos se cuentan por días de calendario", () => {
  assert.equal(diasHasta("2026-12-09T10:00:00", "2026-12-07"), 2);
  assert.equal(diasHasta("2026-12-01", "2026-12-07"), -6);
  assert.equal(diasHasta("no", "2026-12-07"), null);
  assert.equal(sumarDias("2026-12-07", 30), "2027-01-06");
  assert.equal(fechaCorta("2027-01-06"), "6 ene 2027");
  assert.equal(fechaCorta("2026-12-09T10:00:00", { conAnio: false }), "9 dic");
});

test("un préstamo se marca como vencido o a punto de vencer", () => {
  const prestamo = (fechaVencimiento) => ({ fechaPrestamo: "2026-11-09", fechaVencimiento });
  assert.equal(plazoPrestamo(prestamo("2026-12-01"), "2026-12-07").estado, "vencido");
  assert.equal(plazoPrestamo(prestamo("2026-12-09"), "2026-12-07").estado, "pronto");
  assert.equal(plazoPrestamo(prestamo("2026-12-30"), "2026-12-07").estado, "normal");
  assert.equal(plazoPrestamo(prestamo("2026-12-01"), "2026-12-07").progreso, 100);
  assert.equal(textoPlazo(-1), "Venció hace 1 día");
  assert.equal(textoPlazo(0), "Vence hoy");
  assert.equal(textoPlazo(14), "14 días");
});
