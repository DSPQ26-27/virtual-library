import test from "node:test";
import assert from "node:assert/strict";
import {
  erroresConfiguracion, getConfiguracion, guardarConfiguracion,
} from "../src/features/prestamos/servicios/configuracionPrestamos.js";
import { canConfigureLoans } from "../src/features/usuarios/sesion/roles.js";
import { ApiError } from "../src/shared/servicios/http.js";

const inicial = { diasPrestamo: 30, maxPrestamosActivos: 5, maxRenovaciones: 2,
  actualizadoPorId: null, actualizadoPorNombre: null, actualizadoEn: "2026-12-08T10:00:00" };
const nueva = { diasPrestamo: 14, maxPrestamosActivos: 3, maxRenovaciones: 0 };
const csrf = () => Response.json({ headerName: "X-CSRF-TOKEN", token: "token-prueba" });

test("consulta la configuración vigente por el cliente común, con sesión y sin token CSRF", async (t) => {
  t.mock.method(globalThis, "fetch", async (url, opciones) => {
    assert.equal(url, "/api/admin/configuracion-prestamos");
    assert.equal(opciones.method, "GET"); assert.equal(opciones.credentials, "include");
    assert.equal(opciones.headers["X-CSRF-TOKEN"], undefined);
    return Response.json(inicial);
  });
  assert.deepEqual(await getConfiguracion(), inicial);
});

test("rechaza respuestas que no son una configuración válida", async (t) => {
  let body;
  t.mock.method(globalThis, "fetch", async () => Response.json(body));
  for (body of [null, {}, { ...inicial, diasPrestamo: 0 }, { ...inicial, maxRenovaciones: "2" },
    { ...inicial, actualizadoEn: null }, { ...inicial, actualizadoPorId: "7" }])
    await assert.rejects(getConfiguracion(), /formato esperado/);
});

test("el PUT envía solo las tres reglas con el token CSRF y comprueba la respuesta", async (t) => {
  t.mock.method(globalThis, "fetch", async (url, opciones) => {
    if (url.endsWith("/auth/csrf")) return csrf();
    assert.equal(url, "/api/admin/configuracion-prestamos");
    assert.equal(opciones.method, "PUT");
    assert.equal(opciones.headers["X-CSRF-TOKEN"], "token-prueba");
    assert.deepEqual(JSON.parse(opciones.body), nueva);
    return Response.json({ ...nueva, actualizadoPorId: 1, actualizadoPorNombre: "Ana Admin", actualizadoEn: "2026-12-08T11:00:00" });
  });
  const guardada = await guardarConfiguracion({ ...nueva, otro: "no se envía" });
  assert.equal(guardada.actualizadoPorNombre, "Ana Admin");
});

test("valida los límites antes de enviar", async (t) => {
  const stub = t.mock.method(globalThis, "fetch", async () => Response.json(inicial));
  assert.deepEqual(erroresConfiguracion(nueva), {});
  assert.deepEqual(erroresConfiguracion({ diasPrestamo: 0, maxPrestamosActivos: 21, maxRenovaciones: -1 }), {
    diasPrestamo: "Debe estar entre 1 y 365.",
    maxPrestamosActivos: "Debe estar entre 1 y 20.",
    maxRenovaciones: "Debe estar entre 0 y 10.",
  });
  assert.equal(erroresConfiguracion({ ...nueva, diasPrestamo: 2.5 }).diasPrestamo, "Escribe un número entero.");
  assert.equal(erroresConfiguracion({ ...nueva, maxRenovaciones: NaN }).maxRenovaciones, "Escribe un número entero.");
  await assert.rejects(guardarConfiguracion({ ...nueva, diasPrestamo: 366 }),
    (e) => e instanceof ApiError && e.fieldErrors.diasPrestamo === "Debe estar entre 1 y 365.");
  assert.equal(stub.mock.callCount(), 0);
});

test("conserva los errores del servidor por campo y el 403 de permisos", async (t) => {
  let status = 400;
  t.mock.method(globalThis, "fetch", async (url) => url.endsWith("/auth/csrf") ? csrf()
    : Response.json({ message: "Revisa la configuración de préstamos.", codigo: "CONFIGURACION_NO_VALIDA",
      errors: { diasPrestamo: "No puede superar los 365 días." } }, { status }));
  await assert.rejects(guardarConfiguracion(nueva), (e) => e.status === 400 && e.code === "CONFIGURACION_NO_VALIDA"
    && e.fieldErrors.diasPrestamo === "No puede superar los 365 días.");
  status = 403;
  await assert.rejects(getConfiguracion(), (e) => e.status === 403 && /Solo administradores/.test(e.message));
});

test("solo ADMIN puede configurar las reglas de préstamo", () => {
  for (const roles of [["ADMIN"], ["STUDENT", "ADMIN"]]) assert.equal(canConfigureLoans({ roles }), true);
  for (const user of [null, {}, { roles: ["LIBRARIAN"] }, { roles: ["STUDENT"] }, { roles: "ADMIN" }])
    assert.equal(canConfigureLoans(user), false);
});
