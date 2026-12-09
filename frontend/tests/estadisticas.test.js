import test from "node:test";
import assert from "node:assert/strict";
import { getResumenEstadisticas, getLibrosMasPrestados } from "../src/features/prestamos/servicios/estadisticas.js";
import { alCaducarSesion } from "../src/shared/servicios/http.js";

const resumen = { activos: 12, vencidos: 3 };
const libro = { libroId: 7, titulo: "Libro más prestado", totalPrestamos: 20 };
const ranking = { libros: [libro], datosIncompletos: false };

test("consulta ambos endpoints del Gateway con sesión, cancelación y sin CSRF ni escrituras", async (t) => {
  const rutas = [];
  t.mock.method(globalThis, "fetch", async (url, opciones) => {
    rutas.push(url); assert.equal(opciones.method, "GET"); assert.equal(opciones.credentials, "include");
    assert.ok(opciones.signal instanceof AbortSignal); assert.equal(opciones.headers["X-CSRF-TOKEN"], undefined);
    assert.equal(opciones.body, undefined);
    return Response.json(url.endsWith("/resumen") ? resumen : ranking);
  });
  assert.deepEqual(await getResumenEstadisticas(), resumen);
  assert.deepEqual(await getLibrosMasPrestados(), ranking);
  assert.deepEqual(rutas, ["/api/prestamos/estadisticas/resumen", "/api/prestamos/estadisticas/libros-mas-prestados"]);
});

test("admite ceros, ranking vacío y contadores mayores que un entero de 32 bits", async (t) => {
  t.mock.method(globalThis, "fetch", async (url) => Response.json(url.endsWith("/resumen")
    ? { activos: 0, vencidos: 5_000_000_000 } : { libros: [], datosIncompletos: false }));
  assert.deepEqual(await getResumenEstadisticas(), { activos: 0, vencidos: 5_000_000_000 });
  assert.deepEqual(await getLibrosMasPrestados(), { libros: [], datosIncompletos: false });
});

test("conserva el orden y los recuentos aunque falten títulos", async (t) => {
  const respuesta = { libros: [libro, { libroId: 2, titulo: null, totalPrestamos: 3 }], datosIncompletos: true };
  t.mock.method(globalThis, "fetch", async () => Response.json(respuesta));
  assert.deepEqual(await getLibrosMasPrestados(), respuesta);
});

test("rechaza resúmenes incompletos, negativos, decimales y números sin precisión segura", async (t) => {
  let cuerpo;
  t.mock.method(globalThis, "fetch", async () => Response.json(cuerpo));
  for (cuerpo of [null, [], {}, { ...resumen, activos: -1 }, { ...resumen, vencidos: 1.5 },
    { ...resumen, activos: "12" }, { ...resumen, vencidos: null }, { ...resumen, activos: Number.MAX_SAFE_INTEGER + 1 }])
    await assert.rejects(getResumenEstadisticas(), /formato esperado/);
});

test("rechaza rankings inválidos, duplicados o con más de diez libros", async (t) => {
  let cuerpo;
  t.mock.method(globalThis, "fetch", async () => Response.json(cuerpo));
  for (cuerpo of [null, [], {}, { ...ranking, datosIncompletos: "false" }, { ...ranking, libros: [libro, libro] },
    ...[{ ...libro, libroId: 0 }, { ...libro, titulo: " " }, { ...libro, titulo: null },
      { ...libro, totalPrestamos: 0 }, { ...libro, totalPrestamos: -1 }, { ...libro, totalPrestamos: 2.5 },
      { ...libro, totalPrestamos: "20" }].map((l) => ({ ...ranking, libros: [l] })),
    { ...ranking, libros: Array.from({ length: 11 }, (_, i) => ({ ...libro, libroId: i + 1 })) }])
    await assert.rejects(getLibrosMasPrestados(), /formato esperado/);
});

test("el 403 conserva la sesión y el 401 usa el cierre de sesión común", async (t) => {
  let estado = 403, caducidades = 0;
  t.after(alCaducarSesion(() => caducidades++));
  t.mock.method(globalThis, "fetch", async () => new Response(null, { status: estado }));
  for (const consultar of [getResumenEstadisticas, getLibrosMasPrestados]) {
    await assert.rejects(consultar(), (e) => e.status === 403 && /bibliotecarios y administradores/.test(e.message));
  }
  assert.equal(caducidades, 0); estado = 401;
  await assert.rejects(getResumenEstadisticas(), (e) => e.status === 401); assert.equal(caducidades, 1);
});

test("un fallo de red, del Gateway o del JSON no se convierte en cero ni en una lista vacía", async (t) => {
  let respuesta = new Response(null, { status: 503 });
  t.mock.method(globalThis, "fetch", async () => respuesta.clone());
  await assert.rejects(getResumenEstadisticas(), (e) => e.status === 503);
  await assert.rejects(getLibrosMasPrestados(), (e) => e.status === 503);
  respuesta = new Response("<html>error</html>", { status: 200 });
  await assert.rejects(getLibrosMasPrestados(), /formato esperado/);
  t.mock.method(globalThis, "fetch", async () => { throw new TypeError("sin red"); });
  await assert.rejects(getResumenEstadisticas(), /conectar con el servidor/);
});

test("descarta respuestas canceladas, incluido un 401 que no debe cerrar otra sesión", async (t) => {
  let caducidades = 0;
  t.after(alCaducarSesion(() => caducidades++));
  for (const consultar of [getResumenEstadisticas, getLibrosMasPrestados]) {
    const controller = new AbortController();
    t.mock.method(globalThis, "fetch", async () => { controller.abort(); return new Response(null, { status: 401 }); });
    await assert.rejects(consultar({ signal: controller.signal }), { name: "AbortError" });
  }
  assert.equal(caducidades, 0);
});
