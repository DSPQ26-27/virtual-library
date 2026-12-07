import test from "node:test";
import assert from "node:assert/strict";
import { alCaducarSesion, ApiError, enviar, MENSAJES, peticion } from "../src/shared/servicios/http.js";

const csrf = { headerName: "X-CSRF-TOKEN", token: "token-prueba" };

function mockApi(t, handler) {
  return t.mock.method(globalThis, "fetch", async (url, options) =>
    url === "/api/auth/csrf" ? Response.json(csrf) : handler(url, options));
}

test("todas las rutas cuelgan de la URL base del Gateway (/api)", async (t) => {
  const stub = mockApi(t, async () => Response.json({ ok: true }));
  await peticion("/libros");
  assert.equal(stub.mock.calls[0].arguments[0], "/api/libros");
});

test("GET no pide CSRF; POST, PUT y DELETE sí, con la cookie de sesión", async (t) => {
  const stub = mockApi(t, async () => new Response(null, { status: 204 }));
  await peticion("/libros");
  assert.equal(stub.mock.calls[0].arguments[1].headers["X-CSRF-TOKEN"], undefined);
  for (const method of ["POST", "PUT", "DELETE"]) {
    stub.mock.resetCalls();
    await peticion("/libros/1", { method, data: method === "DELETE" ? undefined : { a: 1 } });
    const [urlCsrf, urlOperacion] = stub.mock.calls.map((call) => call.arguments[0]);
    assert.deepEqual([urlCsrf, urlOperacion], ["/api/auth/csrf", "/api/libros/1"]);
    const options = stub.mock.calls[1].arguments[1];
    assert.equal(options.headers["X-CSRF-TOKEN"], csrf.token);
    assert.equal(options.credentials, "include");
  }
});

test("un 401 avisa una sola vez a quien gestiona la sesión", async (t) => {
  let avisos = 0;
  const baja = alCaducarSesion(() => avisos++);
  t.after(baja);
  mockApi(t, async () => new Response(null, { status: 401 }));
  await assert.rejects(peticion("/prestamos/mios"), { status: 401, message: MENSAJES.sesionCaducada });
  assert.equal(avisos, 1);
  await enviar("/auth/me", { avisar401: false });
  assert.equal(avisos, 1, "las rutas de sesión no cuentan como sesión caducada");
});

test("mensajes uniformes para 403, 429, 5xx y códigos sin texto", async (t) => {
  let status;
  mockApi(t, async () => new Response(null, { status }));
  const casos = { 403: MENSAJES.sinPermiso, 429: MENSAJES.demasiadasPeticiones, 500: MENSAJES.servidor, 503: MENSAJES.servidor, 418: MENSAJES.generico };
  for ([status] of Object.entries(casos)) {
    status = Number(status);
    await assert.rejects(peticion("/x"), (error) => error instanceof ApiError && error.status === status && error.message === casos[status]);
  }
});

test("el texto del backend se muestra en errores de negocio, con su código y errores por campo", async (t) => {
  mockApi(t, async () => Response.json({ message: "Ya existe", codigo: "DUPLICADO", errors: { isbn: "Repetido", otro: 3 } }, { status: 409 }));
  await assert.rejects(peticion("/libros", { method: "POST", data: {} }), (error) => {
    assert.equal(error.message, "Ya existe");
    assert.equal(error.code, "DUPLICADO");
    assert.deepEqual(error.fieldErrors, { isbn: "Repetido" });
    return true;
  });
});

test("sin conexión lanza el error común con estado 0", async (t) => {
  t.mock.method(globalThis, "fetch", async () => { throw new TypeError("fetch failed"); });
  await assert.rejects(peticion("/libros"), { name: "ApiError", status: 0, message: MENSAJES.red });
});

test("valida el cuerpo y usa la subclase de error de cada funcionalidad", async (t) => {
  class PruebaError extends ApiError { name = "PruebaError"; }
  mockApi(t, async () => new Response("<html></html>"));
  await assert.rejects(peticion("/x", { valido: Array.isArray, Error: PruebaError }),
    (error) => error instanceof PruebaError && error instanceof ApiError && error.message === MENSAJES.formato);
});

test("la respuesta de una petición ya cancelada se descarta y su 401 no cierra la sesión", async (t) => {
  let avisos = 0;
  t.after(alCaducarSesion(() => avisos++));
  const controller = new AbortController();
  mockApi(t, async () => { controller.abort(); return new Response(null, { status: 401 }); });
  await assert.rejects(peticion("/libros", { signal: controller.signal }), { name: "AbortError" });
  assert.equal(avisos, 0);
});
