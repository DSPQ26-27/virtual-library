import { test, expect, request as peticiones } from '@playwright/test';
import { randomUUID } from 'node:crypto';
import { writeFileSync } from 'node:fs';
import { cpus, totalmem, platform, release } from 'node:os';
import { sql } from '../helpers/datos-supervision.mjs';
import { cargarCatalogoEstadisticas, crearPrestamosEstadisticas, resumirTiempos } from '../helpers/datos-estadisticas.mjs';

const BASE = '/api/prestamos/estadisticas', CLAVE = 'ClaveE2E123!';
const numero = new Intl.NumberFormat('es-ES');
async function cuerpo(respuesta, estado = 200) {
  expect(respuesta.status(), await respuesta.text()).toBe(estado); return respuesta.json();
}
async function escribir(api, ruta, data) {
  const csrf = await cuerpo(await api.get('/api/auth/csrf'));
  return api.post(ruta, { data, headers: { [csrf.headerName]: csrf.token } });
}
async function registrar(api, nombre) {
  return cuerpo(await api.post('/api/auth/register', { data: { nombre, email: `us16-${randomUUID()}@example.com`, password: CLAVE } }), 201);
}
async function entrar(page, cuenta) {
  await page.goto('/login');
  await page.getByLabel('Correo electrónico').fill(cuenta.email); await page.getByLabel('Contraseña').fill(CLAVE);
  await page.getByRole('button', { name: 'Iniciar sesión' }).click();
  await expect(page).toHaveURL(/\/catalogo$/);
}
async function cambiarCatalogo(api, accion) {
  const respuesta = await api.post(`${process.env.E2E_CONTROL_URL}/servicios/catalogo/${accion}`, {
    headers: { 'X-E2E-Token': process.env.E2E_CONTROL_TOKEN },
  });
  expect(respuesta.status()).toBe(200);
}
const fila = (page, id) => page.getByRole('listitem').filter({ has: page.getByText(`Libro #${id}`, { exact: true }) });

test.describe('US16: estadísticas y rendimiento con servicios reales y catálogo completo', () => {
  let api, admin, bibliotecario, estudiante, volumen, datos;
  test.beforeAll(async () => {
    test.setTimeout(300_000);
    api = await peticiones.newContext({ baseURL: process.env.E2E_BASE_URL });
    admin = await registrar(api, 'Administrador US16'); bibliotecario = await registrar(api, 'Bibliotecario US16');
    estudiante = await registrar(api, 'Estudiante US16');
    const titular = await registrar(api, 'Titular de fixtures US16');
    // Arranque de cuentas de personal solo dentro del PostgreSQL E2E identificado por etiqueta.
    sql('usuarios', `UPDATE usuarios SET rol = 'ADMIN' WHERE id = ${admin.id};
      UPDATE usuarios SET rol = 'LIBRARIAN' WHERE id = ${bibliotecario.id};`);
    await cuerpo(await escribir(api, '/api/auth/login', { email: admin.email, password: CLAVE }));
    volumen = cargarCatalogoEstadisticas();
    datos = crearPrestamosEstadisticas(titular.id);
  });
  test.afterEach(async ({ request }) => cambiarCatalogo(request, 'reanudar'));
  test.afterAll(async () => { try { datos?.limpiar(); } finally { await api?.dispose(); } });

  async function respuestas(page, accion) {
    const resumen = page.waitForResponse(r => r.request().method() === 'GET' && new URL(r.url()).pathname === `${BASE}/resumen`);
    const ranking = page.waitForResponse(r => r.request().method() === 'GET' && new URL(r.url()).pathname === `${BASE}/libros-mas-prestados`);
    await accion();
    return { resumen: await cuerpo(await resumen), ranking: await cuerpo(await ranking) };
  }
  async function abrir(page, cuenta = admin) {
    await entrar(page, cuenta);
    return respuestas(page, () => page.getByRole('link', { name: 'Estadísticas', exact: true }).click());
  }
  async function actualizar(page) {
    return respuestas(page, () => page.getByRole('button', { name: 'Actualizar', exact: true }).click());
  }
  async function comprobarVista(page, recibidos, incompletos = false) {
    expect(recibidos.resumen).toEqual(datos.resumen);
    expect(recibidos.ranking).toEqual({ libros: datos.ranking.map(l => incompletos ? { ...l, titulo: null } : l), datosIncompletos: incompletos });
    const actuales = page.getByRole('region', { name: 'Préstamos actuales' });
    for (const n of Object.values(datos.resumen)) await expect(actuales.getByText(numero.format(n), { exact: true })).toBeVisible();
    await expect(page.getByRole('list', { name: 'Libros más prestados' }).getByRole('listitem')).toHaveCount(10);
    for (const libro of datos.ranking) {
      await expect(fila(page, libro.libroId)).toContainText(incompletos ? 'Título no disponible' : libro.titulo);
      await expect(fila(page, libro.libroId).getByText(numero.format(libro.totalPrestamos), { exact: true })).toBeVisible();
    }
  }

  for (const rol of ['administrador', 'bibliotecario']) {
    test(`${rol} consulta resultados conocidos, agrupación, cancelados y empates por la vista real`, async ({ page }) => {
      const recibidos = await abrir(page, rol === 'administrador' ? admin : bibliotecario);
      await comprobarVista(page, recibidos);
      expect(recibidos.ranking.libros[0].totalPrestamos).toBe(13999);
      expect(recibidos.ranking.libros.slice(8).map(l => l.totalPrestamos)).toEqual([5000, 5000]);
      expect(recibidos.ranking.libros[8].libroId).toBeLessThan(recibidos.ranking.libros[9].libroId);
    });
  }

  test('un estudiante y una sesión anónima no acceden a la vista ni a ninguno de sus endpoints', async ({ page, request }) => {
    for (const ruta of ['/resumen', '/libros-mas-prestados']) expect((await request.get(BASE + ruta)).status()).toBe(401);
    await page.goto('/admin/estadisticas'); await expect(page.getByRole('heading', { name: 'Iniciar sesión', exact: true })).toBeVisible();
    await entrar(page, estudiante);
    await expect(page.getByRole('link', { name: 'Estadísticas', exact: true })).toHaveCount(0);
    for (const ruta of ['/resumen', '/libros-mas-prestados']) expect((await page.request.get(BASE + ruta)).status()).toBe(403);
    await page.goto('/admin/estadisticas'); await expect(page.getByRole('heading', { name: 'No tienes permiso', exact: true })).toBeVisible();
  });

  test('un corte real de Catálogo mantiene los recuentos, identifica títulos ausentes y permite recuperarlos', async ({ page, request }) => {
    await comprobarVista(page, await abrir(page));
    try {
      await cambiarCatalogo(request, 'pausar');
      expect((await page.request.get('/api/libros?size=1')).status()).toBe(503);
      await comprobarVista(page, await actualizar(page), true);
      await expect(page.getByText(/Algunos títulos no están disponibles/)).toBeVisible();
      await expect(page.getByText(/Todavía no hay préstamos registrados/)).toHaveCount(0);
    } finally { await cambiarCatalogo(request, 'reanudar'); }
    await comprobarVista(page, await actualizar(page));
    await expect(page.getByText(/Algunos títulos no están disponibles/)).toHaveCount(0);
  });

  test('un préstamo y su devolución reales actualizan el resumen y el histórico del ranking', async ({ page }) => {
    await abrir(page);
    const alumno = await peticiones.newContext({ baseURL: process.env.E2E_BASE_URL });
    try {
      await cuerpo(await escribir(alumno, '/api/auth/login', { email: estudiante.email, password: CLAVE }));
      const prestamo = await cuerpo(await escribir(alumno, '/api/prestamos', { libroId: datos.libroPrestable }), 201);
      datos.resumen.activos++; datos.ranking[2].totalPrestamos++;
      await comprobarVista(page, await actualizar(page));
      await cuerpo(await escribir(alumno, `/api/prestamos/${prestamo.id}/devolucion`));
      datos.resumen.activos--;
      await comprobarVista(page, await actualizar(page));
    } finally { await alumno.dispose(); }
  });

  test('mide endpoints y actualización de React con los 100.000 libros importados y 100.000 préstamos', async ({ page }, testInfo) => {
    test.setTimeout(120_000);
    await comprobarVista(page, await abrir(page));
    const catalogo = await cuerpo(await api.get('/api/libros?size=1'));
    expect(catalogo.totalElements).toBe(volumen.libros);
    const mediciones = {};
    for (const [nombre, esperado] of [['resumen', datos.resumen], ['libros-mas-prestados', { libros: datos.ranking, datosIncompletos: false }]]) {
      const muestrasMs = [];
      for (let i = 0; i < 35; i++) {
        const inicio = performance.now();
        const respuesta = await api.get(`${BASE}/${nombre}`);
        const recibido = await cuerpo(respuesta);
        const duracion = performance.now() - inicio;
        expect(recibido).toEqual(esperado);
        if (i >= 5) muestrasMs.push(duracion);
      }
      mediciones[nombre] = { ...resumirTiempos(muestrasMs), muestrasMs };
    }
    const muestrasVista = [];
    for (let i = 0; i < 10; i++) {
      const inicio = performance.now();
      const recibidos = await actualizar(page);
      await expect(page.getByRole('button', { name: 'Actualizar', exact: true })).toBeEnabled();
      muestrasVista.push(performance.now() - inicio);
      await comprobarVista(page, recibidos);
    }
    mediciones.vista = { ...resumirTiempos(muestrasVista), muestrasMs: muestrasVista };
    const informe = { fechaUtc: new Date().toISOString(), catalogo: volumen, prestamosFixture: 100_000,
      prestamosTotales: Number(sql('prestamos', 'SELECT count(*) FROM prestamos;')),
      concurrencia: 1, calentamientoPorEndpoint: 5, presupuestosMs: { p95Endpoint: 2000, maxEndpoint: 5000, p95Vista: 3000 },
      entorno: { os: `${platform()} ${release()}`, cpu: cpus()[0]?.model, cpusLogicas: cpus().length,
        memoriaGiB: +(totalmem() / 1024 ** 3).toFixed(1), node: process.version, java: 21, postgres: '17.11' }, mediciones };
    const archivo = testInfo.outputPath('estadisticas-100k.json');
    writeFileSync(archivo, JSON.stringify(informe, null, 2));
    await testInfo.attach('Estadísticas 100k: mediciones completas', { path: archivo, contentType: 'application/json' });
    console.log('US16 rendimiento:', JSON.stringify(Object.fromEntries(Object.entries(mediciones).map(([k, { muestrasMs: _muestras, ...m }]) => [k, m]))));
    for (const nombre of ['resumen', 'libros-mas-prestados']) {
      expect(mediciones[nombre].p95Ms).toBeLessThan(2000); expect(mediciones[nombre].maxMs).toBeLessThan(5000);
    }
    expect(mediciones.vista.p95Ms).toBeLessThan(3000);
    for (const width of [320, 768, 1280]) {
      await page.setViewportSize({ width, height: 900 }); await page.evaluate(() => document.fonts.ready);
      expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
      if (width !== 768) {
        const imagen = testInfo.outputPath(`estadisticas-reales-${width}.png`);
        await page.evaluate(() => window.scrollTo(0, 0)); await page.screenshot({ path: imagen, fullPage: true });
        await testInfo.attach(`Estadísticas reales ${width}`, { path: imagen, contentType: 'image/png' });
      }
    }
  });
});
