import test from "node:test";
import assert from "node:assert/strict";
import { getAvisos, marcarAvisoLeido, marcarTodosAvisosLeidos, alCambiarAvisos, notificarCambioAvisos } from "../src/features/prestamos/servicios/avisos.js";
import { requestLoan, returnLoan } from "../src/features/prestamos/servicios/loans.js";
import { alCaducarSesion } from "../src/shared/servicios/http.js";

const aviso = { id: 1, prestamoId: 2, tipo: "PRESTAMO_REALIZADO", mensaje: "Préstamo registrado.", fecha: "2026-12-09T10:00:00.123456", leido: false };
const csrf = () => Response.json({ headerName: "X-CSRF-TOKEN", token: "csrf-prueba" });

test("consulta avisos con sesión, cancelación y sin enviar un destinatario", async (t) => {
  t.mock.method(globalThis, "fetch", async (url, opciones) => {
    assert.equal(url, "/api/avisos"); assert.equal(opciones.method, "GET");
    assert.equal(opciones.credentials, "include"); assert.ok(opciones.signal instanceof AbortSignal);
    assert.equal(opciones.headers["X-CSRF-TOKEN"], undefined);
    return Response.json([aviso]);
  });
  assert.deepEqual(await getAvisos(), [aviso]);
});

test("admite listas vacías y los cuatro tipos de aviso", async (t) => {
  let lista = [];
  t.mock.method(globalThis, "fetch", async () => Response.json(lista));
  assert.deepEqual(await getAvisos(), []);
  lista = ["PRESTAMO_REALIZADO", "VENCIMIENTO_PROXIMO", "DEVOLUCION_REALIZADA", "RESERVA_DISPONIBLE"]
    .map((tipo, i) => ({ ...aviso, id: i + 1, tipo, leido: i === 0 }));
  assert.deepEqual(await getAvisos(), lista);
});

test("rechaza contratos incompletos, tipos desconocidos y avisos duplicados", async (t) => {
  let body;
  t.mock.method(globalThis, "fetch", async () => Response.json(body));
  for (body of [null, {}, [aviso, aviso], [{ ...aviso, id: 0 }], [{ ...aviso, prestamoId: null }],
    [{ ...aviso, tipo: "OTRO" }], [{ ...aviso, mensaje: " " }], [{ ...aviso, mensaje: "x".repeat(501) }],
    [{ ...aviso, fecha: "sin fecha" }], [{ ...aviso, leido: "false" }]])
    await assert.rejects(getAvisos(), /formato esperado/);
});

test("marcar uno o todos usa PATCH sin cuerpo, con cookie y CSRF comunes", async (t) => {
  const rutas = [];
  t.mock.method(globalThis, "fetch", async (url, opciones) => {
    if (url.endsWith("/auth/csrf")) return csrf();
    rutas.push(url); assert.equal(opciones.method, "PATCH");
    assert.equal(opciones.credentials, "include"); assert.equal(opciones.headers["X-CSRF-TOKEN"], "csrf-prueba");
    assert.equal(opciones.body, undefined);
    return new Response(null, { status: 204 });
  });
  await marcarAvisoLeido(1); await marcarTodosAvisosLeidos();
  assert.deepEqual(rutas, ["/api/avisos/1/leido", "/api/avisos/leidos"]);
});

test("un id no válido no envía peticiones", async (t) => {
  const stub = t.mock.method(globalThis, "fetch", async () => csrf());
  for (const id of [0, -1, 0.5, "1", null]) await assert.rejects(marcarAvisoLeido(id), /Aviso no válido/);
  assert.equal(stub.mock.callCount(), 0);
});

test("distingue acceso denegado, aviso inexistente y sesión caducada", async (t) => {
  let status = 403, caducidades = 0;
  t.after(alCaducarSesion(() => caducidades++));
  t.mock.method(globalThis, "fetch", async (url) => url.endsWith("/auth/csrf") ? csrf()
    : Response.json({ codigo: "AVISO_NO_ENCONTRADO", message: "El aviso no existe." }, { status }));
  await assert.rejects(getAvisos(), (e) => e.status === 403 && /estudiantes/.test(e.message));
  status = 404;
  await assert.rejects(marcarAvisoLeido(1), (e) => e.status === 404 && e.code === "AVISO_NO_ENCONTRADO");
  assert.equal(caducidades, 0); status = 401;
  await assert.rejects(getAvisos(), (e) => e.status === 401); assert.equal(caducidades, 1);
});

test("un fallo de conexión o servidor no se trata como una lista vacía", async (t) => {
  t.mock.method(globalThis, "fetch", async () => new Response(null, { status: 503 }));
  await assert.rejects(getAvisos(), (e) => e.status === 503);
  t.mock.method(globalThis, "fetch", async () => { throw new TypeError("sin red"); });
  await assert.rejects(getAvisos(), /conectar con el servidor/);
});

test("descarta respuestas canceladas, incluido su posible 401", async (t) => {
  const controller = new AbortController(); let caducidades = 0;
  t.after(alCaducarSesion(() => caducidades++));
  t.mock.method(globalThis, "fetch", async () => { controller.abort(); return new Response(null, { status: 401 }); });
  await assert.rejects(getAvisos({ signal: controller.signal }), { name: "AbortError" });
  assert.equal(caducidades, 0);
});

test("préstamo y devolución confirmados notifican al contador y permiten cancelar la suscripción", async (t) => {
  let cambios = 0, fallar = false;
  const cancelar = alCambiarAvisos(() => cambios++); t.after(cancelar);
  t.mock.method(globalThis, "fetch", async (url) => {
    if (url.endsWith("/auth/csrf")) return csrf();
    if (fallar) return new Response(null, { status: 503 });
    return url.endsWith("/devolucion") ? Response.json({ id: 1, estado: "DEVUELTO", fechaDevolucion: "2026-12-09T10:00:00" })
      : Response.json({ id: 1, libroId: 2, titulo: "Libro", ejemplarCodigo: "EJ-1", fechaVencimiento: "2027-01-08", estado: "ACTIVO" }, { status: 201 });
  });
  await requestLoan(2); await returnLoan(1); assert.equal(cambios, 2);
  fallar = true; await assert.rejects(requestLoan(2)); assert.equal(cambios, 2);
  cancelar(); notificarCambioAvisos(); assert.equal(cambios, 2);
});
