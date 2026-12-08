import { test, expect, request as peticiones } from '@playwright/test';
import { randomUUID } from 'node:crypto';
import { sql } from '../helpers/datos-supervision.mjs';

const BASE = '/api/usuarios/admin', CLAVE = 'ClaveE2E123!';
const ETIQUETAS = { STUDENT: 'Estudiante', LIBRARIAN: 'Bibliotecario', ADMIN: 'Administrador' };

async function cuerpo(respuesta, estado = 200) {
  expect(respuesta.status(), await respuesta.text()).toBe(estado);
  return respuesta.json();
}
async function escribir(api, metodo, ruta, data) {
  const csrf = await cuerpo(await api.get('/api/auth/csrf'));
  return api.fetch(ruta, { method: metodo, data, headers: { [csrf.headerName]: csrf.token } });
}
async function registrar(api, nombre) {
  const email = `us17-${randomUUID()}@example.com`;
  return cuerpo(await api.post('/api/auth/register', { data: { nombre, email, password: CLAVE } }), 201);
}
async function entrar(page, cuenta) {
  await page.goto('/login');
  await page.getByLabel('Correo electrónico').fill(cuenta.email);
  await page.getByLabel('Contraseña').fill(CLAVE);
  await page.getByRole('button', { name: 'Iniciar sesión' }).click();
  await expect(page).toHaveURL(/\/catalogo$/);
  await expect(page.getByRole('heading', { name: 'Todo el catálogo', exact: true })).toBeVisible();
}
function consulta(page, q) {
  return page.waitForResponse(r => r.request().method() === 'GET' && new URL(r.url()).pathname === BASE &&
    (q === undefined || new URL(r.url()).searchParams.get('q') === q));
}
async function buscar(page, texto) {
  const respuesta = consulta(page, texto.trim());
  await page.getByLabel('Buscar por nombre o correo').fill(texto);
  await page.getByRole('button', { name: 'Buscar', exact: true }).click();
  const datos = await cuerpo(await respuesta);
  await expect(page.getByRole('article')).toHaveCount(datos.content.length);
  return datos;
}
const tarjeta = (page, cuenta) => page.getByRole('article', { name: cuenta.nombre, exact: true });

test.describe('US17: administración con Gateway y servicios reales', () => {
  let api, admin, bibliotecario, estudiante;
  test.beforeAll(async () => {
    api = await peticiones.newContext({ baseURL: process.env.E2E_BASE_URL });
    admin = await registrar(api, 'US17 Administrador');
    // Único cambio directo de rol: arranque del primer ADMIN en el contenedor temporal verificado.
    expect(admin.id).toBeGreaterThan(0);
    sql('usuarios', `UPDATE usuarios SET rol = 'ADMIN' WHERE id = ${admin.id};`);
    await cuerpo(await escribir(api, 'POST', '/api/auth/login', { email: admin.email, password: CLAVE }));
    bibliotecario = await registrar(api, 'US17 Bibliotecario');
    estudiante = await registrar(api, 'US17 Estudiante');
    await cuerpo(await escribir(api, 'PATCH', `${BASE}/${bibliotecario.id}/rol`, { rol: 'LIBRARIAN' }));
    for (let i = 1; i <= 21; i++) await registrar(api, `US17 Cuenta ${String(i).padStart(2, '0')}`);
  });
  test.afterAll(async () => api?.dispose());

  async function abrir(page, cuenta = admin) {
    await entrar(page, cuenta);
    const respuesta = consulta(page);
    await page.getByRole('link', { name: 'Administración de usuarios', exact: true }).click();
    await cuerpo(await respuesta);
    await expect(page.getByRole('heading', { name: 'Administración de usuarios', exact: true })).toBeVisible();
  }
  async function cambiarEstado(page, cuenta, activo) {
    await buscar(page, cuenta.email);
    const fila = tarjeta(page, cuenta), accion = activo ? 'activar' : 'desactivar';
    await fila.getByRole('button', { name: `${activo ? 'Activar' : 'Desactivar'} cuenta de ${cuenta.nombre}` }).click();
    const respuesta = page.waitForResponse(r => r.request().method() === 'PATCH' && new URL(r.url()).pathname === `${BASE}/${cuenta.id}/activo`);
    await fila.getByRole('button', { name: `Sí, ${accion}` }).click();
    expect(await cuerpo(await respuesta)).toMatchObject({ id: cuenta.id, activo });
    await expect(fila.getByText(activo ? 'Activa' : 'Desactivada', { exact: true })).toBeVisible();
  }

  test('ADMIN busca, pagina y consulta cuentas sin exponer credenciales', async ({ page }) => {
    await abrir(page);
    const primera = await buscar(page, 'US17 Cuenta');
    expect(primera).toMatchObject({ page: 0, size: 20, totalElements: 21, totalPages: 2 });
    expect(primera.content).toHaveLength(20);
    expect(primera.content[0]).toMatchObject({ nombre: 'US17 Cuenta 01', rol: 'STUDENT', activo: true });
    expect(primera.content.some(u => 'passwordHash' in u || 'password' in u || 'password_hash' in u)).toBe(false);
    const siguiente = consulta(page, 'US17 Cuenta');
    await page.getByRole('button', { name: 'Siguiente', exact: true }).click();
    const segunda = await cuerpo(await siguiente);
    expect(segunda.page).toBe(1); expect(segunda.content).toHaveLength(1);
    await expect(page.getByText('Página 2 de 2', { exact: true })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Siguiente', exact: true })).toBeDisabled();
    expect((await buscar(page, admin.email.toUpperCase())).content).toEqual([
      expect.objectContaining({ id: admin.id, rol: 'ADMIN', activo: true }),
    ]);
    await expect(tarjeta(page, admin)).toContainText(admin.email);
    await buscar(page, 'sin-resultados-' + randomUUID());
    await expect(page.getByText('No hay usuarios que coincidan con la búsqueda.')).toBeVisible();
  });

  for (const rol of ['estudiante', 'bibliotecario']) {
    test(`${rol} no puede entrar ni modificar cuentas por la API`, async ({ page }) => {
      const cuenta = rol === 'estudiante' ? estudiante : bibliotecario;
      await entrar(page, cuenta);
      await expect(page.getByRole('link', { name: 'Administración de usuarios' })).toHaveCount(0);
      expect((await page.request.get(BASE)).status()).toBe(403);
      for (const [campo, data] of [['activo', { activo: false }], ['rol', { rol: 'ADMIN' }]])
        expect((await escribir(page.request, 'PATCH', `${BASE}/${estudiante.id}/${campo}`, data)).status()).toBe(403);
      await page.goto('/admin/usuarios');
      await expect(page.getByRole('heading', { name: 'No tienes permiso', exact: true })).toBeVisible();
      await expect(page.getByRole('article')).toHaveCount(0);
      const conservada = await cuerpo(await api.get(`${BASE}?q=${encodeURIComponent(estudiante.email)}`));
      expect(conservada.content[0]).toMatchObject({ rol: 'STUDENT', activo: true });
    });
  }

  test('desactivar impide el login y conserva préstamos activos e historial; reactivar recupera el acceso', async ({ page, browser }) => {
    const cuenta = await registrar(api, 'US17 Historial ' + randomUUID().slice(0, 8));
    const contexto = await browser.newContext({ baseURL: process.env.E2E_BASE_URL });
    try {
      await cuerpo(await escribir(contexto.request, 'POST', '/api/auth/login', { email: cuenta.email, password: CLAVE }));
      const titulos = [];
      for (let i = 0; i < 2; i++) {
        const titulo = `US17 Libro ${randomUUID()}`; titulos.push(titulo);
        const libro = await cuerpo(await escribir(api, 'POST', '/api/libros', { titulo, autor: 'Autora US17' }), 201);
        await cuerpo(await escribir(api, 'POST', `/api/libros/${libro.id}/ejemplares`, { codigo: `US17-${randomUUID()}`, estado: 'DISPONIBLE' }), 201);
        const prestamo = await cuerpo(await escribir(contexto.request, 'POST', '/api/prestamos', { libroId: libro.id }), 201);
        if (i === 0) await cuerpo(await escribir(contexto.request, 'POST', `/api/prestamos/${prestamo.id}/devolucion`));
      }
      const antes = await cuerpo(await contexto.request.get('/api/prestamos/mios'));
      expect(antes.activos).toHaveLength(1); expect(antes.historial).toHaveLength(1);
      const resumen = async () => (await cuerpo(await api.get('/api/prestamos?size=100'))).content.filter(p => p.usuarioId === cuenta.id);
      const antesPersonal = await resumen();
      await abrir(page);
      await buscar(page, cuenta.email);
      await tarjeta(page, cuenta).getByRole('button', { name: `Desactivar cuenta de ${cuenta.nombre}` }).click();
      await tarjeta(page, cuenta).getByRole('button', { name: 'Cancelar' }).click();
      expect((await cuerpo(await api.get(`${BASE}?q=${cuenta.email}`))).content[0].activo).toBe(true);
      await cambiarEstado(page, cuenta, false);
      expect(await resumen()).toEqual(antesPersonal);
      expect(antesPersonal).toHaveLength(2);
      expect(antesPersonal.every(p => p.estudianteNombre === cuenta.nombre && p.estudianteEmail === cuenta.email)).toBe(true);
      await escribir(contexto.request, 'POST', '/api/auth/logout');
      const acceso = await contexto.newPage();
      await acceso.goto('/login');
      await acceso.getByLabel('Correo electrónico').fill(cuenta.email);
      await acceso.getByLabel('Contraseña').fill(CLAVE);
      const denegada = acceso.waitForResponse(r => r.request().method() === 'POST' && new URL(r.url()).pathname === '/api/auth/login');
      await acceso.getByRole('button', { name: 'Iniciar sesión' }).click();
      expect((await denegada).status()).toBe(401);
      await expect(acceso.getByRole('alert')).toContainText('Correo o contraseña incorrectos.');
      expect((await contexto.cookies()).some(c => c.name === 'BIBLIOTECA_TOKEN')).toBe(false);
      await cambiarEstado(page, cuenta, true);
      await entrar(acceso, cuenta);
      expect((await cuerpo(await acceso.request.get('/api/auth/me'))).id).toBe(cuenta.id);
      expect(await cuerpo(await acceso.request.get('/api/prestamos/mios'))).toEqual(antes);
      await acceso.goto('/mis-prestamos');
      for (const titulo of titulos) await expect(acceso.getByRole('heading', { name: titulo, exact: true })).toBeVisible();
    } finally { await contexto.close(); }
  });

  test('los cambios de rol se aplican al nuevo login, la navegación y los permisos de las APIs', async ({ page, browser }) => {
    const cuenta = await registrar(api, 'US17 Roles ' + randomUUID().slice(0, 8));
    const contexto = await browser.newContext({ baseURL: process.env.E2E_BASE_URL });
    try {
      const destino = await contexto.newPage();
      await abrir(page);
      for (const rol of ['LIBRARIAN', 'ADMIN', 'STUDENT']) {
        await buscar(page, cuenta.email);
        const fila = tarjeta(page, cuenta);
        await fila.getByLabel(`Rol de ${cuenta.nombre}`).selectOption(rol);
        const respuesta = page.waitForResponse(r => r.request().method() === 'PATCH' && new URL(r.url()).pathname === `${BASE}/${cuenta.id}/rol`);
        await fila.getByRole('button', { name: 'Guardar rol' }).click();
        expect(await cuerpo(await respuesta)).toMatchObject({ id: cuenta.id, rol });
        await expect(fila.getByText(`Rol actual: ${ETIQUETAS[rol]}`, { exact: true })).toBeVisible();
        if (rol !== 'LIBRARIAN') expect((await escribir(destino.request, 'POST', '/api/auth/logout')).status()).toBe(204);
        await entrar(destino, cuenta);
        expect((await cuerpo(await destino.request.get('/api/auth/me'))).roles).toEqual([rol]);
        expect((await destino.request.get(BASE)).status()).toBe(rol === 'ADMIN' ? 200 : 403);
        expect((await destino.request.get('/api/prestamos/mios')).status()).toBe(rol === 'STUDENT' ? 200 : 403);
        expect((await destino.request.get('/api/prestamos?size=1')).status()).toBe(rol === 'STUDENT' ? 403 : 200);
        await expect(destino.getByRole('link', { name: 'Administración de usuarios', exact: true })).toHaveCount(rol === 'ADMIN' ? 1 : 0);
        await expect(destino.getByRole('navigation', { name: 'Navegación principal' })
          .getByRole('link', { name: 'Añadir libro', exact: true })).toHaveCount(rol === 'STUDENT' ? 0 : 1);
      }
    } finally { await contexto.close(); }
  });

  for (const [campo, valor] of [['rol', 'STUDENT'], ['activo', false]]) {
    test(`un JWT ADMIN anterior no permite administrar después de cambiar ${campo}`, async ({ page }) => {
      const cuenta = await registrar(api, 'US17 Sesion ' + randomUUID().slice(0, 8));
      await cuerpo(await escribir(api, 'PATCH', `${BASE}/${cuenta.id}/rol`, { rol: 'ADMIN' }));
      await abrir(page, cuenta);
      await cuerpo(await escribir(api, 'PATCH', `${BASE}/${cuenta.id}/${campo}`, { [campo]: valor }));
      expect((await page.request.get(BASE)).status()).toBe(403);
      for (const [propiedad, data] of [['rol', { rol: 'ADMIN' }], ['activo', { activo: false }]])
        expect((await escribir(page.request, 'PATCH', `${BASE}/${estudiante.id}/${propiedad}`, data)).status()).toBe(403);
      await page.getByRole('button', { name: 'Actualizar', exact: true }).click();
      await expect(page.getByRole('alert')).toContainText('No se ha podido autorizar la operación.');
      await expect(page.getByRole('article')).toHaveCount(0);
    });
  }

  test('exige sesión y CSRF y protege la cuenta propia también por API', async ({ page, request }) => {
    expect((await request.get(BASE)).status()).toBe(401);
    expect((await escribir(request, 'PATCH', `${BASE}/${estudiante.id}/rol`, { rol: 'ADMIN' })).status()).toBe(401);
    await abrir(page); await buscar(page, admin.email);
    const propia = tarjeta(page, admin);
    await expect(propia.getByLabel(`Rol de ${admin.nombre}`)).toBeDisabled();
    await expect(propia.getByRole('button', { name: `Desactivar cuenta de ${admin.nombre}` })).toBeDisabled();
    expect((await page.request.patch(`${BASE}/${estudiante.id}/activo`, { data: { activo: false } })).status()).toBe(403);
    for (const [campo, data] of [['activo', { activo: false }], ['rol', { rol: 'STUDENT' }], ['rol', { rol: 'LIBRARIAN' }]]) {
      const respuesta = await escribir(page.request, 'PATCH', `${BASE}/${admin.id}/${campo}`, data);
      expect((await cuerpo(respuesta, 409)).codigo).toBe('AUTOMODIFICACION_NO_PERMITIDA');
    }
    expect((await cuerpo(await api.get(`${BASE}?q=${admin.email}`))).content[0]).toMatchObject({ id: admin.id, activo: true, rol: 'ADMIN' });
  });

  test('mantiene el diseño responsive con datos reales y nombres largos', async ({ page }, testInfo) => {
    const cuenta = await registrar(api, 'US17' + 'Nombre'.repeat(16));
    await abrir(page); await buscar(page, cuenta.email);
    for (const width of [320, 768, 1280]) {
      await page.setViewportSize({ width, height: 900 });
      await page.evaluate(() => document.fonts.ready);
      await expect(tarjeta(page, cuenta)).toBeVisible();
      await tarjeta(page, cuenta).getByRole('button', { name: `Desactivar cuenta de ${cuenta.nombre}` }).click();
      expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
      if (width !== 768) {
        const imagen = testInfo.outputPath(`usuarios-${width}.png`);
        await page.evaluate(() => window.scrollTo(0, 0));
        await page.screenshot({ path: imagen, fullPage: true });
        await testInfo.attach(`usuarios-${width}`, { path: imagen, contentType: 'image/png' });
      }
      await tarjeta(page, cuenta).getByRole('button', { name: 'Cancelar' }).click();
    }
  });
});
