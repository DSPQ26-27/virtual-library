import { test, expect, request as peticiones } from '@playwright/test';
import { randomUUID } from 'node:crypto';
import { sql } from '../helpers/datos-supervision.mjs';

const CLAVE = 'ClaveE2E123!';
async function cuerpo(respuesta, estado = 200) {
  expect(respuesta.status(), await respuesta.text()).toBe(estado); return respuesta.json();
}
async function escribir(api, metodo, ruta, data) {
  const csrf = await cuerpo(await api.get('/api/auth/csrf'));
  return api.fetch(ruta, { method: metodo, data, headers: { [csrf.headerName]: csrf.token } });
}
async function registrar(api, nombre) {
  return cuerpo(await api.post('/api/auth/register', { data: { nombre, email: `us15-${randomUUID()}@example.com`, password: CLAVE } }), 201);
}
async function entrar(page, cuenta) {
  await page.goto('/login');
  await page.getByLabel('Correo electrónico').fill(cuenta.email);
  await page.getByLabel('Contraseña').fill(CLAVE);
  await page.getByRole('button', { name: 'Iniciar sesión' }).click();
  await expect(page).toHaveURL(/\/catalogo$/);
  await expect(page.getByRole('heading', { name: 'Todo el catálogo', exact: true })).toBeVisible();
}
async function buscar(page, titulo) {
  await page.goto('/catalogo');
  await page.getByLabel('Buscar por título o autor').fill(titulo);
  await page.getByRole('button', { name: 'Buscar', exact: true }).click();
  const ficha = page.getByRole('article').filter({ has: page.getByRole('heading', { name: titulo, exact: true }) });
  await expect(ficha).toBeVisible(); return ficha;
}
const contador = (page, n) => page.getByRole('link', { name: `Mis avisos, ${n} sin leer`, exact: true });
const avisos = async (page) => cuerpo(await page.request.get('/api/avisos'));
async function abrirAvisos(page) {
  await page.getByRole('link', { name: /^Mis avisos,/ }).click();
  await expect(page.getByRole('heading', { name: 'Mis avisos', exact: true })).toBeVisible();
  await expect(page.getByText('Cargando avisos…')).toHaveCount(0);
}
async function prestar(page, titulo) {
  const ficha = await buscar(page, titulo);
  await ficha.getByRole('button', { name: `Pedir préstamo de «${titulo}»` }).click();
  const respuesta = page.waitForResponse(r => r.request().method() === 'POST' && new URL(r.url()).pathname === '/api/prestamos');
  await ficha.getByRole('button', { name: 'Sí, pedir' }).click();
  const prestamo = await cuerpo(await respuesta, 201);
  await expect(page.getByText(/Préstamo confirmado/)).toBeVisible(); return prestamo;
}
async function enlacePrestamos(api, accion) {
  const respuesta = await api.post(`${process.env.E2E_CONTROL_URL}/servicios/prestamos/${accion}`, { headers: { 'X-E2E-Token': process.env.E2E_CONTROL_TOKEN } });
  expect(respuesta.status()).toBe(200);
}

test.describe('US15: avisos con Gateway y servicios reales', () => {
  let api;
  test.beforeAll(async () => {
    api = await peticiones.newContext({ baseURL: process.env.E2E_BASE_URL });
    const admin = await registrar(api, 'Administrador US15');
    expect(admin.id).toBeGreaterThan(0);
    sql('usuarios', `UPDATE usuarios SET rol = 'ADMIN' WHERE id = ${admin.id};`);
    await cuerpo(await escribir(api, 'POST', '/api/auth/login', { email: admin.email, password: CLAVE }));
  });
  test.afterAll(async () => api?.dispose());
  test.afterEach(async ({ request }) => enlacePrestamos(request, 'reanudar'));

  async function libro() {
    const titulo = `US15 Libro ${randomUUID()}`, codigo = `US15-${randomUUID()}`;
    const creado = await cuerpo(await escribir(api, 'POST', '/api/libros', { titulo, autor: 'Autora US15' }), 201);
    await cuerpo(await escribir(api, 'POST', `/api/libros/${creado.id}/ejemplares`, { codigo, estado: 'DISPONIBLE' }), 201);
    return { ...creado, titulo, codigo };
  }

  test('préstamo, devolución y reserva generan avisos privados; lectura individual y masiva persisten', async ({ browser }) => {
    const contextos = await Promise.all([browser.newContext({ baseURL: process.env.E2E_BASE_URL }), browser.newContext({ baseURL: process.env.E2E_BASE_URL })]);
    try {
      const [a, b] = await Promise.all(contextos.map(c => c.newPage()));
      const ana = await registrar(api, 'Estudiante A US15'), bea = await registrar(api, 'Estudiante B US15');
      const obra = await libro();
      await entrar(a, ana); await expect(contador(a, 0)).toBeVisible();
      await abrirAvisos(a); await expect(a.getByText('Todavía no tienes avisos.')).toBeVisible();
      const prestamo = await prestar(a, obra.titulo);
      await expect(contador(a, 1)).toBeVisible();
      expect((await avisos(a)).map(n => n.tipo)).toEqual(['PRESTAMO_REALIZADO']);
      await entrar(b, bea);
      await expect(async () => { const ficha = await buscar(b, obra.titulo); await expect(ficha).toContainText('Sin ejemplares disponibles', { timeout: 1000 }); }).toPass({ timeout: 15_000 });
      await b.getByRole('button', { name: `Apuntarme a la lista de espera de «${obra.titulo}»` }).click();
      await expect(b.getByText('Te has apuntado. Puedes consultar la solicitud en Mis reservas.')).toBeVisible();
      expect(await avisos(b)).toEqual([]);
      await a.goto('/mis-prestamos');
      await a.getByRole('button', { name: `Devolver «${obra.titulo}»` }).click();
      await a.getByRole('button', { name: 'Sí, devolver' }).click();
      await expect(a.getByText(/Devolución de/)).toBeVisible(); await expect(contador(a, 2)).toBeVisible();
      const propiosA = await avisos(a), propiosB = await avisos(b);
      expect(propiosA.map(n => n.tipo).sort()).toEqual(['DEVOLUCION_REALIZADA', 'PRESTAMO_REALIZADO']);
      expect(propiosA.every(n => n.prestamoId === prestamo.id)).toBe(true);
      expect(propiosB.map(n => n.tipo).sort()).toEqual(['PRESTAMO_REALIZADO', 'RESERVA_DISPONIBLE']);
      await abrirAvisos(b); await expect(contador(b, 2)).toBeVisible();
      await expect(b.getByRole('heading', { name: 'Reserva disponible', exact: true })).toBeVisible();
      for (const n of propiosB) await expect(b.locator(`#aviso-${n.id}`)).toContainText(obra.codigo);
      for (const n of propiosA) await expect(b.locator(`#aviso-${n.id}`)).toHaveCount(0);
      const intento = await escribir(a.request, 'PATCH', `/api/avisos/${propiosB[0].id}/leido`);
      expect(intento.status()).toBe(404);
      await b.locator(`#aviso-${propiosB[0].id}`).getByRole('button', { name: 'Marcar como leído' }).click();
      await expect(contador(b, 1)).toBeVisible();
      expect((await avisos(a)).every(n => !n.leido)).toBe(true);
      await b.getByRole('button', { name: 'Marcar todos como leídos' }).click(); await expect(contador(b, 0)).toBeVisible();
      await b.reload(); await expect(contador(b, 0)).toBeVisible();
      await expect(b.getByRole('article')).toHaveCount(2); expect((await avisos(b)).every(n => n.leido)).toBe(true);
    } finally { await Promise.all(contextos.map(c => c.close())); }
  });

  test('el planificador real genera el aviso de vencimiento y el estudiante lo consulta', async ({ page }) => {
    const cuenta = await registrar(api, 'Vencimiento US15'), obra = await libro();
    await entrar(page, cuenta); const prestamo = await prestar(page, obra.titulo);
    // Avanza solo las fechas de esta fixture; el aviso lo crea el planificador real, no el test.
    sql('prestamos', `UPDATE prestamos SET fecha_prestamo = LOCALTIMESTAMP - INTERVAL '28 days', fecha_vencimiento = LOCALTIMESTAMP + INTERVAL '2 days' WHERE id = ${prestamo.id};`);
    await expect(async () => expect((await avisos(page)).filter(n => n.tipo === 'VENCIMIENTO_PROXIMO')).toHaveLength(1)).toPass({ timeout: 15_000 });
    await abrirAvisos(page); await expect(contador(page, 2)).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Próximo vencimiento', exact: true })).toBeVisible();
    await page.getByRole('button', { name: 'Marcar todos como leídos' }).click(); await expect(contador(page, 0)).toBeVisible();
    await page.reload(); await expect(contador(page, 0)).toBeVisible();
    expect((await avisos(page)).filter(n => n.tipo === 'VENCIMIENTO_PROXIMO')).toHaveLength(1);
  });

  test('sin sesión o con rol de personal no se accede a la lista ni a las acciones', async ({ page, browser, request }) => {
    expect((await request.get('/api/avisos')).status()).toBe(401);
    expect((await escribir(request, 'PATCH', '/api/avisos/leidos')).status()).toBe(401);
    await page.goto('/mis-avisos'); await expect(page.getByRole('heading', { name: 'Iniciar sesión', exact: true })).toBeVisible();
    for (const rol of ['LIBRARIAN', 'ADMIN']) {
      const cuenta = await registrar(api, `Personal US15 ${rol}`);
      await cuerpo(await escribir(api, 'PATCH', `/api/usuarios/admin/${cuenta.id}/rol`, { rol }));
      const contexto = await browser.newContext({ baseURL: process.env.E2E_BASE_URL });
      try {
        const personal = await contexto.newPage(); await entrar(personal, cuenta);
        await expect(personal.getByRole('link', { name: /^Mis avisos,/ })).toHaveCount(0);
        expect((await personal.request.get('/api/avisos')).status()).toBe(403);
        expect((await escribir(personal.request, 'PATCH', '/api/avisos/leidos')).status()).toBe(403);
        await personal.goto('/mis-avisos'); await expect(personal.getByRole('heading', { name: 'No tienes permiso', exact: true })).toBeVisible();
      } finally { await contexto.close(); }
    }
  });

  test('los errores reales del servicio se muestran y permiten recuperar consulta y lectura', async ({ page, request }) => {
    const cuenta = await registrar(api, 'Errores US15'), obra = await libro();
    await entrar(page, cuenta); await prestar(page, obra.titulo); await abrirAvisos(page);
    try {
      await enlacePrestamos(request, 'pausar');
      await page.getByRole('button', { name: 'Marcar como leído', exact: true }).click();
      await expect(page.getByRole('alert')).toContainText('no está disponible');
      await expect(page.getByText('No leído', { exact: true })).toBeVisible();
      await page.getByRole('button', { name: 'Actualizar', exact: true }).click();
      await expect(page.getByRole('link', { name: 'Mis avisos, no disponibles', exact: true })).toBeVisible();
      await expect(page.getByText('Todavía no tienes avisos.')).toHaveCount(0);
    } finally { await enlacePrestamos(request, 'reanudar'); }
    await page.getByRole('button', { name: 'Reintentar', exact: true }).click(); await expect(contador(page, 1)).toBeVisible();
    await page.getByRole('button', { name: 'Marcar como leído', exact: true }).click(); await expect(contador(page, 0)).toBeVisible();
  });

  test('el indicador y la lista con mensajes reales mantienen el diseño responsive', async ({ page }, testInfo) => {
    const cuenta = await registrar(api, 'Responsive US15'), obra = await libro();
    await entrar(page, cuenta); await prestar(page, obra.titulo); await abrirAvisos(page);
    for (const width of [320, 768, 1280]) {
      await page.setViewportSize({ width, height: 900 }); await page.evaluate(() => document.fonts.ready);
      await expect(contador(page, 1)).toBeVisible();
      expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
      if (width !== 768) {
        const imagen = testInfo.outputPath(`avisos-${width}.png`);
        await page.evaluate(() => window.scrollTo(0, 0)); await page.screenshot({ path: imagen, fullPage: true });
        await testInfo.attach(`avisos-${width}`, { path: imagen, contentType: 'image/png' });
      }
    }
  });
});
