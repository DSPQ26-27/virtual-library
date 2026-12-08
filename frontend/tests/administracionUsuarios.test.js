import test from "node:test";
import assert from "node:assert/strict";
import { getUsuarios, setUsuarioActivo, setUsuarioRol } from "../src/features/usuarios/servicios/administracion.js";
import { canManageUsers } from "../src/features/usuarios/sesion/roles.js";
import { alCaducarSesion, ApiError } from "../src/shared/servicios/http.js";

const cuenta = { id: 2, nombre: "Beto", email: "beto@example.com", rol: "STUDENT", activo: true };
const pagina = (content = [cuenta], extra = {}) => ({
  content, page: 0, size: 20, totalElements: content.length, totalPages: content.length ? 1 : 0, ...extra,
});
const csrf = () => Response.json({ headerName: "X-CSRF-TOKEN", token: "token-prueba" });

test("busca usuarios por el cliente común, con sesión, cancelación y parámetros codificados", async (t) => {
  t.mock.method(globalThis, "fetch", async (url, opciones) => {
    const consulta = new URL(url, "http://localhost");
    assert.equal(consulta.pathname, "/api/usuarios/admin");
    assert.equal(consulta.searchParams.get("q"), "Beto & %_");
    assert.equal(consulta.searchParams.get("page"), "2");
    assert.equal(consulta.searchParams.get("size"), "10");
    assert.equal(opciones.method, "GET"); assert.equal(opciones.credentials, "include");
    assert.equal(opciones.headers["X-CSRF-TOKEN"], undefined);
    assert.ok(opciones.signal instanceof AbortSignal);
    return Response.json(pagina([], { page: 2, size: 10 }));
  });
  await getUsuarios({ q: " Beto & %_ ", page: 2, size: 10 });
});

test("admite listas vacías, los tres roles y cuentas desactivadas", async (t) => {
  let body = pagina([]);
  t.mock.method(globalThis, "fetch", async () => Response.json(body));
  assert.deepEqual(await getUsuarios(), body);
  body = pagina(["STUDENT", "LIBRARIAN", "ADMIN"].map((rol, i) => ({ ...cuenta, id: i + 1, rol, activo: i !== 0 })));
  assert.deepEqual(await getUsuarios(), body);
});

test("rechaza respuestas de listado que incumplen el contrato", async (t) => {
  let body;
  t.mock.method(globalThis, "fetch", async () => Response.json(body));
  for (body of [null, [], {}, pagina([cuenta, cuenta]), pagina([{ ...cuenta, id: 0 }]),
    pagina([{ ...cuenta, nombre: " " }]), pagina([{ ...cuenta, email: null }]),
    pagina([{ ...cuenta, rol: "ROOT" }]), pagina([{ ...cuenta, activo: "true" }]),
    pagina([cuenta], { page: 1 }), pagina([cuenta], { size: 10 }),
    pagina([cuenta], { totalElements: -1 }), pagina([cuenta], { totalPages: 7 })])
    await assert.rejects(getUsuarios(), (error) => error instanceof ApiError && /formato esperado/.test(error.message));
});

test("valida búsqueda, paginación y cambios antes de enviar peticiones", async (t) => {
  const stub = t.mock.method(globalThis, "fetch", async () => Response.json(pagina()));
  for (const opciones of [{ q: null }, { q: "x".repeat(255) }, { page: -1 }, { page: 0.5 },
    { page: 2147483647 }, { size: 0 }, { size: 101 }]) await assert.rejects(getUsuarios(opciones), ApiError);
  for (const operacion of [() => setUsuarioActivo(0, true), () => setUsuarioActivo(2, "false"),
    () => setUsuarioRol(2, "ROOT"), () => setUsuarioRol("2", "ADMIN")]) await assert.rejects(operacion(), ApiError);
  assert.equal(stub.mock.callCount(), 0);
});

test("los PATCH envían solo el campo solicitado con la cookie y el token CSRF comunes", async (t) => {
  let esperado;
  t.mock.method(globalThis, "fetch", async (url, opciones) => {
    if (url.endsWith("/auth/csrf")) return csrf();
    const [campo, valor] = esperado;
    assert.equal(url, `/api/usuarios/admin/2/${campo}`);
    assert.equal(opciones.method, "PATCH"); assert.equal(opciones.credentials, "include");
    assert.equal(opciones.headers["X-CSRF-TOKEN"], "token-prueba");
    assert.deepEqual(JSON.parse(opciones.body), { [campo]: valor });
    return Response.json({ ...cuenta, [campo]: valor });
  });
  for (const activo of [false, true]) {
    esperado = ["activo", activo]; assert.equal((await setUsuarioActivo(2, activo)).activo, activo);
  }
  for (const rol of ["STUDENT", "LIBRARIAN", "ADMIN"]) {
    esperado = ["rol", rol]; assert.equal((await setUsuarioRol(2, rol)).rol, rol);
  }
});

test("no confirma un cambio si la respuesta corresponde a otra cuenta o a otro valor", async (t) => {
  let body;
  t.mock.method(globalThis, "fetch", async (url) => url.endsWith("/auth/csrf") ? csrf() : Response.json(body));
  for (body of [null, { ...cuenta, id: 3, activo: false }, cuenta])
    await assert.rejects(setUsuarioActivo(2, false), /formato esperado/);
  body = cuenta;
  await assert.rejects(setUsuarioRol(2, "ADMIN"), /formato esperado/);
});

test("conserva los errores de negocio y distingue los permisos de la sesión caducada", async (t) => {
  let status = 409, caducidades = 0;
  t.after(alCaducarSesion(() => caducidades++));
  t.mock.method(globalThis, "fetch", async (url) => url.endsWith("/auth/csrf") ? csrf()
    : Response.json({ message: "No puedes desactivar tu propia cuenta.", codigo: "AUTOMODIFICACION_NO_PERMITIDA" }, { status }));
  await assert.rejects(setUsuarioActivo(2, false), (e) => e.status === 409 && e.code === "AUTOMODIFICACION_NO_PERMITIDA");
  status = 403;
  await assert.rejects(getUsuarios(), (e) => e.status === 403 && /administrador activa/.test(e.message));
  assert.equal(caducidades, 0);
  status = 401;
  await assert.rejects(getUsuarios(), (e) => e.status === 401);
  assert.equal(caducidades, 1);
});

test("los fallos de servidor y conexión no se convierten en listas vacías", async (t) => {
  t.mock.method(globalThis, "fetch", async () => new Response(null, { status: 503 }));
  await assert.rejects(getUsuarios(), (e) => e.status === 503);
  t.mock.method(globalThis, "fetch", async () => { throw new TypeError("sin red"); });
  await assert.rejects(getUsuarios(), /conectar con el servidor/);
});

test("solo ADMIN puede administrar cuentas", () => {
  for (const roles of [["ADMIN"], ["STUDENT", "ADMIN"]]) assert.equal(canManageUsers({ roles }), true);
  for (const user of [null, {}, { roles: ["LIBRARIAN"] }, { roles: ["STUDENT"] }, { roles: [] }, { roles: "ADMIN" }])
    assert.equal(canManageUsers(user), false);
});
