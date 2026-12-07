import { test, expect, request as peticiones } from '@playwright/test';
import { crearDatosSupervision, CLAVE_SUPERVISION } from '../helpers/datos-supervision.mjs';

test.describe('US13: supervisión con Gateway y servicios reales', () => {
  let datos;

  test.beforeAll(async () => {
    const api = await peticiones.newContext({ baseURL: process.env.E2E_BASE_URL });
    try { datos = await crearDatosSupervision(api); }
    finally { await api.dispose(); }
  });
  test.afterAll(() => datos?.limpiar());
  test.afterEach(async ({ request }) => {
    for (const servicio of ['usuarios', 'catalogo']) await cambiarServicio(request, servicio, 'reanudar');
  });

  async function entrar(page, cuenta) {
    await page.goto('/login');
    await page.getByLabel('Correo electrónico').fill(cuenta.email);
    await page.getByLabel('Contraseña').fill(CLAVE_SUPERVISION);
    await page.getByRole('button', { name: 'Iniciar sesión' }).click();
    await expect(page).toHaveURL(/\/catalogo$/);
    await expect(page.getByRole('heading', { name: 'Todo el catálogo', exact: true })).toBeVisible();
  }

  function respuestaPrestamos(page, comprobar = () => true) {
    return page.waitForResponse(response => {
      const url = new URL(response.url());
      return response.request().method() === 'GET' && url.pathname === '/api/prestamos' && comprobar(url.searchParams);
    });
  }

  async function leerRespuesta(respuesta) {
    expect(respuesta.status()).toBe(200);
    return respuesta.json();
  }

  async function abrir(page, cuenta = datos.bibliotecario) {
    await entrar(page, cuenta);
    const respuesta = respuestaPrestamos(page);
    await page.getByRole('link', { name: 'Supervisión de préstamos', exact: true }).click();
    const pagina = await leerRespuesta(await respuesta);
    await expect(page.getByRole('heading', { name: 'Supervisión de préstamos', exact: true })).toBeVisible();
    await expect(page.getByRole('article')).toHaveCount(pagina.content.length);
    return pagina;
  }

  async function filtrar(page, estado) {
    const respuesta = respuestaPrestamos(page, params => params.get('estado') === estado && params.get('page') === '0');
    await page.getByLabel('Estado del préstamo').selectOption(estado);
    const pagina = await leerRespuesta(await respuesta);
    await expect(page.getByRole('article')).toHaveCount(pagina.content.length);
    expect(pagina.content.every(fila => fila.estado === estado)).toBe(true);
    return pagina;
  }

  async function actualizar(page) {
    const respuesta = respuestaPrestamos(page);
    await page.getByRole('button', { name: 'Actualizar', exact: true }).click();
    const pagina = await leerRespuesta(await respuesta);
    await expect(page.getByRole('article')).toHaveCount(pagina.content.length);
    return pagina;
  }

  async function cambiarServicio(api, servicio, accion) {
    const respuesta = await api.post(`${process.env.E2E_CONTROL_URL}/servicios/${servicio}/${accion}`, {
      headers: { 'X-E2E-Token': process.env.E2E_CONTROL_TOKEN },
    });
    expect(respuesta.status()).toBe(200);
  }

  function tarjeta(page, id) {
    return page.getByRole('article').filter({ has: page.locator(`#supervision-prestamo-${id}`) });
  }

  for (const rol of ['bibliotecario', 'administrador']) {
    test(`${rol} consulta préstamos con los datos reales de Usuarios y Catálogo`, async ({ page }) => {
      const pagina = await abrir(page, datos[rol]);
      expect(pagina.datosIncompletos).toBe(false);
      expect(pagina.totalElements).toBeGreaterThanOrEqual(datos.filas.length);
      const respuesta = await page.request.get('/api/prestamos?size=100&sort=fechaPrestamo,desc');
      const completa = await leerRespuesta(respuesta);
      for (const esperada of datos.filas) {
        expect(completa.content.find(fila => fila.id === esperada.id)).toMatchObject({
          usuarioId: esperada.usuarioId, estudianteNombre: esperada.estudianteNombre,
          estudianteEmail: esperada.estudianteEmail, libroId: esperada.libroId,
          titulo: esperada.titulo, ejemplarCodigo: esperada.ejemplarCodigo, estado: esperada.estado,
        });
      }
      const visible = pagina.content.find(fila => datos.filas.some(esperada => esperada.id === fila.id));
      expect(visible).toBeTruthy();
      await expect(tarjeta(page, visible.id)).toContainText(visible.estudianteNombre);
      await expect(tarjeta(page, visible.id)).toContainText(visible.estudianteEmail);
      await expect(tarjeta(page, visible.id)).toContainText(visible.titulo);
      await expect(tarjeta(page, visible.id)).toContainText(visible.ejemplarCodigo);
    });
  }

  test('filtros, paginación, vencidos e historial corresponden a las respuestas reales', async ({ page }) => {
    await abrir(page);
    const activos = await filtrar(page, 'ACTIVO');
    expect(activos.totalElements).toBeGreaterThanOrEqual(21);
    expect(activos.content).toHaveLength(20);
    await expect(page.getByRole('navigation', { name: 'Paginación de préstamos' })).toContainText('Página 1 de');
    const respuestaSegunda = respuestaPrestamos(page, params => params.get('estado') === 'ACTIVO' && params.get('page') === '1');
    await page.getByRole('button', { name: 'Siguiente', exact: true }).click();
    const segunda = await leerRespuesta(await respuestaSegunda);
    await expect(page.getByRole('navigation', { name: 'Paginación de préstamos' })).toContainText('Página 2 de');
    expect(segunda.content.every(fila => fila.estado === 'ACTIVO')).toBe(true);
    expect(segunda.content.some(fila => activos.content.some(primera => primera.id === fila.id))).toBe(false);

    const vencidos = await filtrar(page, 'VENCIDO');
    const vencido = datos.filas.find(fila => fila.estado === 'VENCIDO');
    expect(vencidos.content.map(fila => fila.id)).toContain(vencido.id);
    await expect(tarjeta(page, vencido.id).getByText('Vencido', { exact: true })).toBeVisible();
    await expect(tarjeta(page, vencido.id).getByText('Vencido', { exact: true })).toHaveClass(/text-destructive-text/);
    await expect(tarjeta(page, vencido.id).getByText('Activo', { exact: true })).toHaveCount(0);

    const historial = await filtrar(page, 'DEVUELTO');
    await expect(page.getByRole('heading', { name: 'Historial de devoluciones', exact: true })).toBeVisible();
    for (const devuelto of datos.filas.filter(fila => fila.estado === 'DEVUELTO')) {
      expect(historial.content.map(fila => fila.id)).toContain(devuelto.id);
      const fecha = devuelto.fechaDevolucion.slice(0, 10).split('-').reverse().join('/');
      await expect(tarjeta(page, devuelto.id)).toContainText(fecha);
      await expect(tarjeta(page, devuelto.id).getByText('Vencido', { exact: true })).toHaveCount(0);
    }
    const respuestaOrden = respuestaPrestamos(page, params => params.get('sort') === 'fechaDevolucion,asc');
    await page.getByLabel('Orden por fecha de devolución').selectOption('asc');
    const ordenada = await leerRespuesta(await respuestaOrden);
    const fechas = ordenada.content.map(fila => Date.parse(fila.fechaDevolucion));
    expect(fechas).toEqual([...fechas].sort((a, b) => a - b));
  });

  test('un estudiante no ve el enlace y no puede acceder al panel ni a su API', async ({ page }) => {
    await entrar(page, datos.estudiante);
    await expect(page.getByRole('link', { name: 'Supervisión de préstamos' })).toHaveCount(0);
    for (const estado of ['', 'ACTIVO', 'VENCIDO', 'DEVUELTO']) {
      const respuesta = await page.request.get(`/api/prestamos${estado ? `?estado=${estado}` : ''}`);
      expect(respuesta.status()).toBe(403);
    }
    await page.goto('/admin/prestamos');
    await expect(page.getByRole('heading', { name: 'No tienes permiso', exact: true })).toBeVisible();
    await expect(page.getByRole('article')).toHaveCount(0);
    expect((await page.request.get('/api/prestamos/mios')).status()).toBe(200);
  });

  for (const servicio of ['usuarios', 'catalogo']) {
    test(`el panel conserva los préstamos y recupera los datos cuando falla ${servicio}`, async ({ page, request }) => {
      const inicial = await abrir(page);
      expect(inicial.datosIncompletos).toBe(false);
      try {
        await cambiarServicio(request, servicio, 'pausar');
        const pruebaDeCaida = await page.request.get(servicio === 'usuarios' ? '/api/auth/me' : '/api/libros?size=1');
        expect(pruebaDeCaida.status()).toBe(503);
        const incompleta = await actualizar(page);
        expect(incompleta.datosIncompletos).toBe(true);
        expect(incompleta.totalElements).toBe(inicial.totalElements);
        expect(incompleta.content.map(fila => fila.id)).toEqual(inicial.content.map(fila => fila.id));
        const primera = tarjeta(page, incompleta.content[0].id);
        if (servicio === 'usuarios') {
          expect(incompleta.content.every(fila => fila.estudianteNombre === null && fila.estudianteEmail === null)).toBe(true);
          await expect(primera).toContainText('Nombre no disponible');
          await expect(primera).toContainText(inicial.content[0].titulo);
        } else {
          expect(incompleta.content.every(fila => fila.titulo === null)).toBe(true);
          await expect(primera.getByRole('heading', { name: 'Título no disponible', exact: true })).toBeVisible();
          await expect(primera).toContainText(inicial.content[0].estudianteNombre);
        }
      } finally { await cambiarServicio(request, servicio, 'reanudar'); }
      const recuperada = await actualizar(page);
      expect(recuperada.datosIncompletos).toBe(false);
      await expect(tarjeta(page, recuperada.content[0].id)).toContainText(inicial.content[0].estudianteNombre);
      await expect(tarjeta(page, recuperada.content[0].id)).toContainText(inicial.content[0].titulo);
    });
  }

  test('el panel con datos reales mantiene el diseño responsive', async ({ page }, testInfo) => {
    await abrir(page);
    await filtrar(page, 'VENCIDO');
    for (const width of [320, 768, 1280]) {
      await page.setViewportSize({ width, height: 900 });
      await page.evaluate(() => document.fonts.ready);
      expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
      await expect(page.getByLabel('Estado del préstamo')).toBeVisible();
      if (width !== 768) {
        const archivo = testInfo.outputPath(`supervision-${width}.png`);
        await page.screenshot({ path: archivo, fullPage: true });
        await testInfo.attach(`Supervisión a ${width} px`, { path: archivo, contentType: 'image/png' });
      }
    }
  });
});
