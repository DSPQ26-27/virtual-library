import test from "node:test";
import assert from "node:assert/strict";
import { getSupervisedLoans } from "../src/features/prestamos/servicios/supervision.js";
import { LoanError, TITULO_NO_DISPONIBLE } from "../src/features/prestamos/servicios/loans.js";
import { canSuperviseLoans } from "../src/features/usuarios/sesion/roles.js";
import { alCaducarSesion } from "../src/shared/servicios/http.js";

const prestamo = {
  id: 1, usuarioId: 2, estudianteNombre: "Ana García", estudianteEmail: "ana@example.com",
  libroId: 3, titulo: "Don Quijote", ejemplarId: 4, ejemplarCodigo: "EJ-004",
  fechaPrestamo: "2026-11-01T10:00:00", fechaVencimiento: "2026-12-01T10:00:00",
  fechaDevolucion: null, estado: "VENCIDO",
};
const pagina = (content = [prestamo], extra = {}) => ({
  content, page: 0, size: 20, totalElements: content.length, totalPages: content.length ? 1 : 0, ...extra,
});

test("consulta supervisión a través del cliente común, con sesión y paginación", async (t) => {
  t.mock.method(globalThis, "fetch", async (url, opciones) => {
    const consulta = new URL(url, "http://localhost");
    assert.equal(consulta.pathname, "/api/prestamos");
    assert.equal(consulta.searchParams.has("estado"), false);
    assert.equal(consulta.searchParams.get("page"), "0");
    assert.equal(consulta.searchParams.get("size"), "20");
    assert.equal(consulta.searchParams.get("sort"), "fechaPrestamo,desc");
    assert.equal(opciones.method, "GET");
    assert.equal(opciones.credentials, "include");
    assert.equal(opciones.headers["X-CSRF-TOKEN"], undefined);
    assert.ok(opciones.signal instanceof AbortSignal);
    return Response.json(pagina());
  });
  assert.deepEqual(await getSupervisedLoans(), pagina());
});

test("envía cada filtro al servidor y la ordenación del historial", async (t) => {
  let esperado;
  t.mock.method(globalThis, "fetch", async (url) => {
    const params = new URL(url, "http://localhost").searchParams;
    assert.equal(params.get("estado"), esperado);
    assert.equal(params.get("sort"), "fechaDevolucion,asc");
    assert.equal(params.get("page"), "2");
    assert.equal(params.get("size"), "10");
    return Response.json(pagina([], { page: 2, size: 10 }));
  });
  for (esperado of ["ACTIVO", "VENCIDO", "DEVUELTO"]) {
    await getSupervisedLoans({ estado: esperado, page: 2, size: 10, sort: "fechaDevolucion,asc" });
  }
});

test("admite una lista vacía y el historial de devoluciones", async (t) => {
  let body = pagina([]);
  t.mock.method(globalThis, "fetch", async () => Response.json(body));
  assert.deepEqual(await getSupervisedLoans(), body);
  body = pagina([{ ...prestamo, estado: "DEVUELTO", fechaDevolucion: "2026-12-02T09:30:00" }]);
  assert.deepEqual(await getSupervisedLoans({ estado: "DEVUELTO" }), body);
});

test("conserva préstamos con datos personales o título no disponibles", async (t) => {
  t.mock.method(globalThis, "fetch", async () => Response.json(pagina([
    { ...prestamo, estudianteNombre: null, estudianteEmail: null, titulo: null },
  ])));
  const { content } = await getSupervisedLoans();
  assert.equal(content[0].titulo, TITULO_NO_DISPONIBLE);
  assert.equal(content[0].estudianteNombre, null);
  assert.equal(content[0].usuarioId, prestamo.usuarioId);
});

test("rechaza respuestas que no respetan el contrato de supervisión", async (t) => {
  let body;
  t.mock.method(globalThis, "fetch", async () => Response.json(body));
  const casos = [null, [], {}, pagina([prestamo, prestamo]),
    pagina([{ ...prestamo, usuarioId: 0 }]),
    pagina([{ ...prestamo, estudianteNombre: "" }]),
    pagina([{ ...prestamo, estudianteEmail: undefined }]),
    pagina([{ ...prestamo, titulo: " " }]),
    pagina([{ ...prestamo, ejemplarId: null }]),
    pagina([{ ...prestamo, ejemplarCodigo: "" }]),
    pagina([{ ...prestamo, fechaVencimiento: "sin fecha" }]),
    pagina([{ ...prestamo, estado: "OTRO" }]),
    pagina([{ ...prestamo, estado: "DEVUELTO" }]),
    pagina([{ ...prestamo, fechaDevolucion: "2026-12-02" }]),
    pagina([prestamo], { totalPages: 7 }),
    pagina([prestamo], { totalElements: -1 }),
    pagina([prestamo], { page: 1 }),
  ];
  for (body of casos) {
    await assert.rejects(getSupervisedLoans(), (error) => error instanceof LoanError && /formato esperado/.test(error.message));
  }
});

test("rechaza estados distintos al filtro solicitado", async (t) => {
  t.mock.method(globalThis, "fetch", async () => Response.json(pagina()));
  await assert.rejects(getSupervisedLoans({ estado: "ACTIVO" }), /formato esperado/);
});

test("valida filtros y paginación antes de enviar peticiones", async (t) => {
  const stub = t.mock.method(globalThis, "fetch", async () => Response.json(pagina()));
  for (const opciones of [{ estado: "OTRO" }, { page: -1 }, { page: 0.5 }, { size: 0 }, { size: 101 }, { sort: "usuarioId,desc" }]) {
    await assert.rejects(getSupervisedLoans(opciones), /filtros.*no son válidos/);
  }
  assert.equal(stub.mock.callCount(), 0);
});

test("403 conserva la sesión y 401 activa el mecanismo común de caducidad", async (t) => {
  let status = 403;
  let caducidades = 0;
  t.after(alCaducarSesion(() => caducidades++));
  t.mock.method(globalThis, "fetch", async () => new Response(null, { status }));
  await assert.rejects(getSupervisedLoans(), (error) => error.status === 403 && /bibliotecarios y administradores/.test(error.message));
  assert.equal(caducidades, 0);
  status = 401;
  await assert.rejects(getSupervisedLoans(), (error) => error.status === 401);
  assert.equal(caducidades, 1);
});

test("informa de API pendiente, errores del Gateway y conexión sin convertirlos en listas vacías", async (t) => {
  let status;
  t.mock.method(globalThis, "fetch", async () => new Response(null, { status }));
  for (status of [404, 405]) await assert.rejects(getSupervisedLoans(), /todavía no está disponible/);
  status = 503;
  await assert.rejects(getSupervisedLoans(), (error) => error.status === 503);
  t.mock.method(globalThis, "fetch", async () => { throw new TypeError("sin red"); });
  await assert.rejects(getSupervisedLoans(), /conectar con el servidor/);
});

test("descarta una respuesta cancelada antes de procesarla", async (t) => {
  const controller = new AbortController();
  t.mock.method(globalThis, "fetch", async () => { controller.abort(); return Response.json(pagina()); });
  await assert.rejects(getSupervisedLoans({ signal: controller.signal }), { name: "AbortError" });
});

test("solo bibliotecarios y administradores pueden supervisar", () => {
  for (const roles of [["LIBRARIAN"], ["ADMIN"], ["STUDENT", "LIBRARIAN"]]) {
    assert.equal(canSuperviseLoans({ roles }), true);
  }
  for (const user of [null, {}, { roles: ["STUDENT"] }, { roles: [] }, { roles: "ADMIN" }]) {
    assert.equal(canSuperviseLoans(user), false);
  }
});
